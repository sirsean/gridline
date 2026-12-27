# Background concepts

Four static wallpaper directions, generated with the built-in image-generation tool. Exact prompts are saved in `prompts.json`. These are preview assets for selection.

- A: `a-signal-plane.png` — perspective wireframe plane.
- B: `b-black-alloy.png` — beveled matte metal and yellow inlays.
- C: `c-trace.png` — perimeter circuit paths and a quiet center.
- D: `d-night-district.png` — dark city silhouettes and amber windows.

Open [the comparison template](comparison.template.html) in a browser to see the four wallpapers behind the launcher mockup. Click an option or press A–D to enlarge it. Escape returns to the comparison. Use Show launcher to toggle the foreground.

To create a portable page with all four images and the font embedded, run this from the repository root.

```sh
python3 tools/build-background-preview.py --directory preview/backgrounds
```

The generated `index.html` stays local. The comparison does not change either installed app.
