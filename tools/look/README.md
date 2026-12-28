# Patterns behind the screens

The app can show a pattern behind its screens: silk, glow or ribbed glass. This folder makes the pattern files. They have
no color in them: the app calculates the colors from the page, the accent and what the user chose, once, and then has a
plain picture.

## Make everything again

```
node tools/look/make.mjs
```

Needs Node 22 or later and no packages. It takes about ten seconds and writes

- `app/src/main/assets/look/`: the patterns, about 1.4 MB together
- `app/src/main/java/tv/own/owntv/ui/look/LookRecipes.kt`: the numbers that belong to them

The same recipes give the same files. Commit both. Then run the tests of `tv.own.owntv.ui.look`: they check that text
stays readable on every pattern with every hue, second hue and strength.

## Change a look

The recipes in `recipes/` are the source: `silk.js`, `grain.js` (called glow in the app) and `ribbed.js`. They have the
form of the prototype the looks were drawn in, so a newer recipe can be copied over the old one as it is. Then run the
command above. A key the tool does not know stops it, because the look would come out different.

The page and panel colors come from `StageTokens.kt`. Run the command again when those change.

When text moves to another place on a screen, change `app/src/test/resources/look/texts.txt` as well.

## Compare with drawn pictures

```
node tools/look/check.mjs <folder with pictures> [folder for the comparisons]
```

The first folder has `<look>/<picture>-<theme>-<accent>.png` from the prototype. A mean difference under 2 of 255 is
good: grain falls differently every time, and edges move by a fraction of a pixel.

## What is where

| File | What it does |
| --- | --- |
| `shapes.mjs` | Calculates the shape and light of each look. The formulas of the prototype. |
| `color.mjs` | The color lists in OKLCH. `LookColors.kt` has the same maths: change both. |
| `pattern.mjs` | The file format, explained at the top. `LookPainter.kt` reads it. |
| `paint.mjs` | Colors a pattern the way the app does, for `check.mjs`. |
| `png.mjs` | Reads and writes PNG. |

A pattern is two or three smooth planes at a lower resolution. Silk and ribbed glass: lightness around the page, place in
the color list, and share of the color. Glow: place in the color list, and how much grain there is. The grain itself is one
tile of 256 by 256, `grain.tile`. The app draws straight lines between the values, looks the color up in a table and adds a
dither smaller than one step of the screen, so dark gradients show no stripes.
