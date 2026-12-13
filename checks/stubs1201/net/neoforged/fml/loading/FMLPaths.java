package net.neoforged.fml.loading;
import java.nio.file.Path;
public enum FMLPaths { CONFIGDIR; public Path get() { return Path.of(System.getProperty("neif.checkdir", "/tmp/stubcheck"), "config"); } }
