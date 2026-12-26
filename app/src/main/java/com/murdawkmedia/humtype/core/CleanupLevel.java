package com.murdawkmedia.humtype.core;

public enum CleanupLevel {
  NONE("none"),
  LIGHT("light");

  public final String key;
  CleanupLevel(String key) {
    this.key = key;
  }

  public static CleanupLevel fromPreferences(String stored, boolean legacyFillers) {
    if (stored == null)
      return legacyFillers ? LIGHT : NONE;
    return LIGHT.key.equals(stored) ? LIGHT : NONE;
  }
}
