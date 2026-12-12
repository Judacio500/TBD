package io.github.judacio500.yahplatform.sdk;

public enum InputMode
{
    STATE("state"), EVENT("event");

    final String wire;

    InputMode(String wire)
    {
        this.wire = wire;
    }
}
