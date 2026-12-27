# Trace variations

Four new static wallpaper concepts generated with the built-in image-generation tool, using the original `../backgrounds/c-trace.png` as a style reference. These are options for selection, not an installed TV update.

- C1 Sparse: fewer traces and extensive black space.
- C2 Microtrace: dense hairline routing with dimmer yellow accents.
- C3 Bus lines: larger geometric paths, visible across a room.
- C4 Offset: asymmetrical branching at the upper-right and lower-left.

Open [the comparison template](comparison.template.html) in a browser to see the four wallpapers behind the launcher mockup. Click an option or press 1–4 to enlarge it. Escape returns to the comparison. Use Show launcher to toggle the foreground.

To create a portable page with all four images and the font embedded, run this from the repository root.

```sh
python3 tools/build-background-preview.py --directory preview/trace-variants
```

The generated `index.html` stays local. The comparison does not change either installed app.
