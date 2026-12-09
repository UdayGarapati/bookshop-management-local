package com.bookshop.auth;

/**
 * Account profile and credential record persisted in the credentials CSV.
 */
public record UserAccount(
    String username,
    String passwordHash,
    String role,
    String fullName,
    String email,
    String phone,
    String address,
    String city,
    String postalCode
) {
    public UserAccount(String username, String passwordHash, String role, String fullName) {
        this(username, passwordHash, role, fullName, "", "", "", "", "");
    }
}
