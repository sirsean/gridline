# Trace in magenta and neon teal

Four color edits made with the built-in image tool. Neon teal replaces the green traces and nodes in the previous magenta/green options. Magenta paths and black negative space are retained. Exact prompts and edit targets are in `prompts.json`.

Open [the comparison template](comparison.template.html) in a browser to see the four wallpapers behind the launcher mockup. Click an option or press 1–4 to enlarge it. Escape returns to the comparison. Use Show launcher to toggle the foreground.

To create a portable page with all four images and the font embedded, run this from the repository root.

```sh
python3 tools/build-background-preview.py --directory preview/trace-teal
```

The generated `index.html` stays local. The comparison does not change either installed app.
