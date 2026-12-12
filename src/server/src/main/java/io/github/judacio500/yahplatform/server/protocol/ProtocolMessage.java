package io.github.judacio500.yahplatform.server.protocol;

import com.fasterxml.jackson.databind.node.ObjectNode;

/* Validated C03/C04/C05 envelope. Payload belongs to the caller; do not mutate after handing it off. */
public record ProtocolMessage(String type, String id, ObjectNode payload) {}
