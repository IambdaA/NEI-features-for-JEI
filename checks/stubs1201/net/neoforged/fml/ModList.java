package net.neoforged.fml;
import java.util.Optional;
public class ModList {
  public static ModList get() { return new ModList(); }
  public static class Info { public String getDisplayName() { return "Name"; } }
  public static class Container { public Info getModInfo() { return new Info(); } }
  public Optional<Container> getModContainerById(String id) { return Optional.of(new Container()); }
}
