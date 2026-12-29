package com.ias.entitlement.api.policy;

import com.ias.entitlement.contract.CapabilityRequest;
import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EntitlementEvaluator;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dynamically loads the compiled Kotlin DSL policy JAR ({@code entitlement-mappings.jar})
 * from a configurable filesystem path using a safe {@link URLClassLoader} and
 * {@link AtomicReference}, verifying its SHA-256 checksum whenever a companion {@code .sha256}
 * file is present.
 */
@Component
public class PolicyJarLoader implements EntitlementEvaluator {

    private static final Logger log = LoggerFactory.getLogger(PolicyJarLoader.class);

    private final Path jarPath;
    private final AtomicReference<LoadedPolicy> activePolicy = new AtomicReference<>();

    public PolicyJarLoader(@Value("${policy.jar.path}") String configuredPath) {
        this.jarPath = resolveJarPath(configuredPath);
        reload();
    }

    public synchronized void reload() {
        if (!Files.isRegularFile(jarPath)) {
            throw new IllegalStateException("Policy JAR not found at: " + jarPath.toAbsolutePath());
        }

        verifySha256IfPresent(jarPath);

        try {
            URL jarUrl = jarPath.toUri().toURL();
            // Parent-first delegation ensures entitlement-contract types are shared with api-service
            URLClassLoader classLoader = new URLClassLoader(
                    new URL[]{jarUrl},
                    EntitlementEvaluator.class.getClassLoader()
            );

            EntitlementEvaluator evaluator = ServiceLoader.load(EntitlementEvaluator.class, classLoader)
                    .findFirst()
                    .orElseThrow(() -> {
                        closeQuietly(classLoader);
                        return new IllegalStateException(
                                "No EntitlementEvaluator SPI implementation found in policy JAR: " + jarPath);
                    });

            LoadedPolicy previous = activePolicy.getAndSet(new LoadedPolicy(evaluator, classLoader));
            if (previous != null) {
                closeQuietly(previous.classLoader());
            }

            log.info("Loaded policy JAR {} (mappingVersion={}, capabilities={})",
                    jarPath.toAbsolutePath(),
                    evaluator.mappingVersion(),
                    evaluator.registeredCapabilities().size());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load policy JAR from " + jarPath, ex);
        }
    }

    @Override
    public Decision evaluate(CapabilityRequest request) {
        return currentEvaluator().evaluate(request);
    }

    @Override
    public String mappingVersion() {
        return currentEvaluator().mappingVersion();
    }

    @Override
    public List<String> registeredCapabilities() {
        return currentEvaluator().registeredCapabilities();
    }

    public Path loadedJarPath() {
        return jarPath;
    }

    private EntitlementEvaluator currentEvaluator() {
        LoadedPolicy loaded = activePolicy.get();
        if (loaded == null) {
            throw new IllegalStateException("No policy evaluator is currently loaded");
        }
        return loaded.evaluator();
    }

    private void verifySha256IfPresent(Path jar) {
        Path checksumPath = Path.of(jar.toString() + ".sha256");
        if (!Files.isRegularFile(checksumPath)) {
            log.warn("No SHA-256 checksum file found at {}; skipping checksum verification", checksumPath);
            return;
        }

        try {
            String raw = Files.readString(checksumPath, StandardCharsets.UTF_8).trim();
            String expectedHex = raw.split("\\s+")[0].toLowerCase();
            byte[] jarBytes = Files.readAllBytes(jar);
            String actualHex = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(jarBytes));

            if (!expectedHex.equals(actualHex)) {
                throw new SecurityException(
                        "Policy JAR SHA-256 mismatch! expected=" + expectedHex + ", actual=" + actualHex);
            }
            log.info("Verified SHA-256 checksum for {}: {}", jar.getFileName(), actualHex);
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Failed to verify SHA-256 checksum for " + jar, ex);
        }
    }

    private static Path resolveJarPath(String configuredPath) {
        Path primary = Path.of(configuredPath);
        if (Files.isRegularFile(primary)) {
            return primary.toAbsolutePath().normalize();
        }
        // Fallback when running bootRun from monorepo root vs api-service subdir
        Path fromRoot = Path.of("entitlement-mappings-kotlin/build/libs/entitlement-mappings.jar");
        if (Files.isRegularFile(fromRoot)) {
            return fromRoot.toAbsolutePath().normalize();
        }
        return primary.toAbsolutePath().normalize();
    }

    @PreDestroy
    void shutdown() {
        LoadedPolicy loaded = activePolicy.getAndSet(null);
        if (loaded != null) {
            closeQuietly(loaded.classLoader());
        }
    }

    private static void closeQuietly(URLClassLoader loader) {
        try {
            loader.close();
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    private record LoadedPolicy(EntitlementEvaluator evaluator, URLClassLoader classLoader) {
    }
}
