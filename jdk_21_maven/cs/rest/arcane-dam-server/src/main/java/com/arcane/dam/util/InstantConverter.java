package com.arcane.dam.util;

import java.time.Instant;

public class InstantConverter {
    public String convert(Instant instant) {
        return instant.toString();
    }

    public Instant unconvert(String value) {
        return Instant.parse(value);
    }
}
