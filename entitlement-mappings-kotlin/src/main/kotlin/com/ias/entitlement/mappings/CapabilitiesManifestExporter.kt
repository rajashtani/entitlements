package com.ias.entitlement.mappings

import java.io.File

/**
 * Exports the compiled capability registry as a deterministic JSON manifest
 * so frontend and backend capability keys never drift.
 */
fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "Output path for capabilities.json is required" }
    val outFile = File(args[0])
    outFile.parentFile?.mkdirs()

    val descriptors = IasPhase1Mappings.engine.descriptors()
    val sb = StringBuilder()
    sb.append("{\n")
    sb.append("  \"mappingVersion\": \"").append(escapeJson(IasPhase1Mappings.MAPPING_VERSION)).append("\",\n")
    sb.append("  \"capabilities\": [\n")
    descriptors.forEachIndexed { idx, d ->
        sb.append("    {\n")
        sb.append("      \"key\": \"").append(escapeJson(d.key)).append("\",\n")
        sb.append("      \"category\": \"").append(escapeJson(d.category)).append("\",\n")
        sb.append("      \"description\": \"").append(escapeJson(d.description)).append("\"\n")
        sb.append("    }")
        if (idx < descriptors.lastIndex) sb.append(",")
        sb.append("\n")
    }
    sb.append("  ]\n")
    sb.append("}\n")

    outFile.writeText(sb.toString())
}

private fun escapeJson(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")
