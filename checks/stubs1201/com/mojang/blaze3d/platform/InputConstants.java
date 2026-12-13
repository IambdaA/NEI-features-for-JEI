package com.mojang.blaze3d.platform;
public class InputConstants {
  public static class Key {}
  public enum Type { KEYSYM; public Key getOrCreate(int code) { return new Key(); } }
}
