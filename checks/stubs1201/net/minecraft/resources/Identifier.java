package net.minecraft.resources;
public final class Identifier {
  private final String s;
  private Identifier(String s) { this.s = s; }
  public String getNamespace() { return s.substring(0, s.indexOf(':')); }
  public String getPath() { return s.substring(s.indexOf(':') + 1); }
  public static Identifier parse(String s) { return new Identifier(s); }
  public static Identifier fromNamespaceAndPath(String a, String b) { return new Identifier(a + ":" + b); }
  @Override public String toString() { return s; }
  @Override public boolean equals(Object o) { return o instanceof Identifier i && i.s.equals(s); }
  @Override public int hashCode() { return s.hashCode(); }
}
