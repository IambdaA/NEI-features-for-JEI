# Contributing

Thanks for helping out. Bug reports, translations and code are all welcome.

## Reporting a bug

Open an issue with your Minecraft version, loader (Forge, NeoForge or Fabric), the versions of JEI (or EMI) and this mod,
what you did and what happened. A `latest.log` or crash report helps a lot. If it happens in a modpack, name the pack and
its version.

## Translating

All of the mod's text is in one file per language:

```
common/src/main/resources/assets/neiaddon/lang/
    en_us.json   <- English, the source
    de_de.json   <- German, and so on
```

The file name is Minecraft's language code in lowercase (`de_de`, `fr_fr`, `pt_br`, `zh_cn`, `ja_jp`, ...). The code of the
language you play in is shown in Minecraft's language menu, and the full list is on the
[Minecraft Wiki](https://minecraft.wiki/w/Language).

### Steps

1. Fork the repository and pick the branch of any Minecraft version. The lang files are the same on every version
   branch, so one pull request is enough; it gets copied to the others.
2. Copy `en_us.json` to `<your code>.json` in the same folder, or open the existing file for your language.
3. Translate the text on the right of each line. Leave the keys on the left as they are.
4. Check it (below) and open a pull request with just the lang file.

You don't have to translate everything at once. Any line missing from your file shows in English, so a partial
translation is fine and can be finished later.

### Rules for the text

- `%s` is a value the mod fills in (a number, an item name, a key). Keep every `%s` of the English line. If your language
  needs them in a different order, number them: `%2$s ... %1$s` (the first `%s` of the English line is `%1$s`, the
  second `%2$s`).
- A percent sign that is just a percent sign is written `%%`.
- `§` followed by a letter or digit is a Minecraft colour code (`§7` grey, `§6` gold, `§r` reset). Keep them around the
  same words.
- Key names such as `LMB`, `SHIFT` or `CTRL` can be translated if players of your language know them by another name.
- Keep the file valid JSON: every line except the last ends with a comma, and a `"` inside a text is written `\"`.

### Checking a translation

- Without building anything: put the file in a resource pack, at `assets/neiaddon/lang/<your code>.json`, load the
  pack in game and switch to your language. Changes show after `F3 + T`.
- With the source: `./gradlew neiChecks` runs `LangCheck`, which fails on broken JSON, a key that English doesn't
  have (a typo or a renamed key) or a `%` mark that doesn't fit the English line. It also prints how many lines of each
  language are translated.

When the English text changes, new keys show up in `en_us.json`. Comparing your file with it (or the count that
`LangCheck` prints) shows what is left to translate.

## Code

See `BUILDING.md` for how to build and test. Text a player can read goes in `en_us.json` and is looked up in code with
`Lang.get("neiaddon....")` (or `Lang.text` for a chat component); `LangCheck` fails the build on English written
straight into the code. Please keep changes small and say what you tested in game.
