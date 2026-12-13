package net.minecraft.network.chat.contents;
public class TranslatableContents implements net.minecraft.network.chat.ComponentContents {
  private final String key; private final Object[] args;
  public TranslatableContents(String key, Object... args) { this.key = key; this.args = args; }
  public String getKey() { return key; }
  public Object[] getArgs() { return args; }
}
