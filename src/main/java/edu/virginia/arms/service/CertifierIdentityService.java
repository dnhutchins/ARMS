package edu.virginia.arms.service;

import edu.virginia.arms.entity.User;
import edu.virginia.arms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Maps an ARMS login to the opaque identifier Source Systems use for that person.
 *
 * <p>{@code certifierHint} is opaque (§3.1.1), so ARMS may not derive "user:dhutchins" from
 * the login "dhutchins". An administrator records the identifier on the user; without one,
 * the login itself is used.</p>
 *
 * <p>POC limit: one identifier per user, shared by all Source Systems. Sources that name the
 * same person differently will need a per-connector mapping.</p>
 */
@Service
@RequiredArgsConstructor
public class CertifierIdentityService {

    private final UserRepository userRepository;

    public String identifierFor(String username) {
        return userRepository.findByUsernameAndDeletedAtIsNull(username)
                .map(User::getSarmIdentifier)
                .filter(id -> !id.isBlank())
                .orElse(username);
    }
}
