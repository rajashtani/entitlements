package com.ias.entitlement.api.admin;

import java.util.Collection;
import java.util.Optional;

/**
 * Pluggable user directory lookup boundary backing typeahead user search and firm user listings.
 */
public interface UserDirectoryProvider {

    Collection<AdminDtos.UserDirectoryRecord> findAll();

    Optional<AdminDtos.UserDirectoryRecord> findByLoginId(String loginId);
}
