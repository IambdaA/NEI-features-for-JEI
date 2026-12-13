package net.minecraft.network.chat;
public interface Component extends FormattedText {
  String getString();
  default net.minecraft.util.FormattedCharSequence getVisualOrderText() { return null; }
  static Component literal(String s) { return new Impl(s); }
  static Component empty() { return new Impl(""); }
  default Component append(Component c) { return this; }
  static Component translatable(String s, Object... a) { return new Impl(s); }
  default ComponentContents getContents() { return null; }
  default java.util.List<Component> getSiblings() { return java.util.List.of(); }
  class Impl implements Component { String s; Impl(String s) { this.s = s; } public String getString() { return s; } }
}
