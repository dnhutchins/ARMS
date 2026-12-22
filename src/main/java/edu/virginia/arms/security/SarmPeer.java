package edu.virginia.arms.security;

import java.util.UUID;

/** A Source System authenticated on the event return channel by its own token (§4.7, §7). */
public record SarmPeer(UUID connectorId, String connectorName) {

    @Override
    public String toString() {
        return connectorName;
    }
}
