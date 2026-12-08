# Chat Translator (Forge 1.20.1)

Client-side Minecraft chat auto-translator. Write in any language — the message goes to chat in the server language (Russian by default); other players' messages are translated for you, the original is shown on hover.

- GUI menu (Right Alt / chat button / `/tr`), language picker with search (~130 languages)
- Separate translator choice for your and others' messages, ★ quality 1–10 and live ping per engine
- Engines: MyMemory, Google (4 endpoints), optional DeepL / Azure / LibreTranslate / Lingva with your own key
- Low latency: hedged requests (backup engine kicks in if the first is slow), cache, instant send when text is already in the target language, all network off the game thread

User guide (RU / KO): [GUIDE.md](GUIDE.md)

## Build

JDK 17, then:

```
gradle build
```

The jar appears in `build/libs/`. Put it into `mods/` (client only).

## License

MIT
