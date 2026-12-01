package com.neha.StreamHub.security;

import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.repositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    // Loads user details from the database for authentication.
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {

        // Uses case-insensitive email lookup and retrieves the stored password.
        return userRepository.findByEmailIgnoreCase(username)
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password!!"));
    }
}