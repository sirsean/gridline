# Trace in magenta and green

Four palette edits of the existing Trace variations, generated with the built-in image tool. Magenta replaces yellow signal paths; green replaces grey traces and cyan nodes. The original compositions and quiet black centers are retained. Exact prompts and edit targets are saved in `prompts.json`.

Open [the comparison template](comparison.template.html) in a browser to see the four wallpapers behind the launcher mockup. Click an option or press 1–4 to enlarge it. Escape returns to the comparison. Use Show launcher to toggle the foreground.

To create a portable page with all four images and the font embedded, run this from the repository root.

```sh
python3 tools/build-background-preview.py --directory preview/trace-neon
```

The generated `index.html` stays local. The comparison does not change either installed app.
