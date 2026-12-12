package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.node.ObjectNode;

/** Runs on a room-specific notification worker, never the pipe reader. Keep callbacks short. */
public interface RoomListener
{
    default void onSnapshot(Snapshot snapshot) {}
    default void onGameEvent(ObjectNode event) {}
    default void onGameOver(ObjectNode result) {}
    default void onError(EngineException error) {}
    default void onFailure(EngineException failure) {}
}
