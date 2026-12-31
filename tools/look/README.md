# Patterns behind the screens

The app can show a pattern behind its screens: silk, glow or ribbed glass. This folder makes the pattern files. They have
no color in them: the app calculates the colors from the page, the accent and what the user chose, once, and then has a
plain picture.

## Make everything again

```
node tools/look/make.mjs
```

Needs Node 22 or later and no packages. It takes about ten seconds and writes

- `app/src/main/assets/look/`: the patterns, about 1.5 MB together
- `app/src/main/java/tv/own/owntv/ui/look/LookRecipes.kt`: the numbers that belong to them

The same recipes give the same files. Commit both. Then run the tests of `tv.own.owntv.ui.look`: they check that text
stays readable on every pattern with every hue, second hue and strength.

## Change a look

The recipes in `recipes/` are the source: `silk.js`, `grain.js` (called glow in the app) and `ribbed.js`. They have the
form of the prototype the looks were drawn in, so a newer recipe can be copied over the old one as it is. Then run the
command above. A key the tool does not know stops it, because the look would come out different.

The page and panel colors come from `StageTokens.kt`. Run the command again when those change.

When text moves to another place on a screen, change `app/src/test/resources/look/texts.txt` as well.

A picture can be put together from others (`LookPicture.of`). Ribbed glass does that for every page with a menu: `strip`
lies in the menu and `foot` in the corner at the bottom, with bare page between them. So there is no file for it, the still
picture is two small ones, and the panel of the player uses the same `foot`.

## Compare with drawn pictures

```
node tools/look/check.mjs <folder with pictures> [folder for the comparisons]
```

The first folder has `<look>/<picture>-<theme>-<accent>.png` from the prototype. A mean difference under 2 of 255 is
good: grain falls differently every time, and edges move by a fraction of a pixel.

## The moving picture

The same files also make the picture that moves (`LookMotion.kt`, `LookScene.kt`, `LookRenderer.kt`). The graphics chip
gets the pattern and the color table as textures. Slow waves move the place where the pattern is read; without them it is
the still picture, so the one can take over from the other. Grain and ribs stand still.

It has a surface of its own under the window, with fifteen pictures a second. The surface covers the whole screen, so it
never changes its size when a page changes. Only cells of 40 pixels with something in them are drawn, the rest is wiped:

| Picture | Surface | Pixels drawn |
| --- | --- | --- |
| Silk, home | 960 x 540 | 0.06 million |
| Silk, profiles | 960 x 540 | 0.12 million |
| Silk, lists | 960 x 540 | 0.03 million |
| Glow, home | 1920 x 1080 | 0.43 million |
| Glow, profiles | 1920 x 1080 | 0.96 million |
| Glow, lists | 1920 x 1080 | 0.34 million |
| Ribbed, menu and corner | 1920 x 270 | 0.09 million |
| Ribbed, profiles | 1920 x 270 | 0.52 million |

Film details and the programmes of a channel are a page over the whole app and the panel of the player lies over a video, so
those always have the still picture.

Every pixel takes three texture reads. What it costs besides that is counted with the offline compiler of Arm, in cycles of a
core for one pixel; the reads take 1.5 at rest and 2 in a change, half of that on a G57, and on the larger chips that is what counts:

| Picture | Mali-G31 | Mali-G51 | Mali-G52 | Mali-G57 |
| --- | --- | --- | --- | --- |
| Silk and ribbed glass at rest | 2.3 | 1.5 | 0.8 | 0.6 |
| Glow at rest | 1.8 | 1.2 | 0.6 | 0.4 |
| Silk in a change | 4.8 | 3.2 | 1.6 | 1.2 |
| Glow in a change | 2.8 | 1.8 | 0.9 | 0.6 |
| Ribbed glass in a change | 4.9 | 3.3 | 1.6 | 1.3 |

Three things keep that low. Lightness and color are worked out in half precision, but never a place in a texture. The
dither goes on by the same amount per pixel, so the corners of a cell have it and the chip draws the line between them. And
a third and a fourth picture are only read when somebody turned back halfway. A dither from a texture was slower where the
reads count, and so was one shader for the whole width that looks per pixel whether it is in the column.

Glow has a surface as fine as the screen,
because its grain is; a rib is only fine across, so ribbed glass has a quarter of the lines.

For the same reason the graphics chip gets only every other row of the ribbed files. Each of its patterns is as large as the
screen, mostly bare page, and there are three: the page that moves, the same page for the way to other screens, and the
whole screen. That is 3.1 MB of patterns together, at 1 MB each. One silk pattern is 0.5 MB, because it is half as fine
across.

Some text stands close to a bright part. `PINS` in `LookScene.kt` keeps the picture still there. When `LookColorsTest` fails
on a moving picture after a recipe has changed, add the place it names, or give the waves a shorter reach. In the corner of
ribbed glass, where lists go on over it, the bright ribs stand still like that, and only the light goes through them.

## From one screen to the next

When the next screen has another picture of the same look, the one changes its shape into the other in about half a second
(`LookGlide.kt`, `LookNet.kt`, `look_glide*`). `glide.mjs` makes two more files for every silk and glow picture:

- `-net.look`: a net of places on the screen. The same entry is the same piece of the band or the cloth in every picture
  of a look. On the way each piece lies between its places.
- `-far.look`: the pattern once more, coarser, with what lies outside the screen. Pieces come from there and go there.

The shader reads the pattern of both pictures, each at its own place, and mixes them before they get their color. That is
why there is one band all the time and never two. Ribbed glass needs no files for this: its ribs stay where they are, the
glass comes in from the menu and the light behind it rises, while the light in the corner goes down.

The column beside the menu is part of some pictures. On other screens it has a fill of its own or is not there at all, so at
rest the surface shows the panel color only where the picture has it. When a screen with a fill goes, the surface takes over
its color and lets it fade; when one comes, its fill comes up in a quarter of a second.

Nothing is made for a picture, at rest or on the way: no list, no buffer and no text. What does not change is told to the chip
once, and the cells of every way there is are on the chip before the first change.

A pixel takes four reads instead of three, and six when somebody goes to a third page halfway. In the column beside
the menu it is one more for glow and two more for silk while the panel comes or goes. Glow draws 0.4 to 0.9 million pixels
on the way, silk 0.1 to 0.3 and ribbed glass 0.52. It draws every picture of the screen, or every second one when the
graphics chip needs more than 11 ms. That is measured where nobody sees it, before the first change, and never changes
during a change (`LookStride.kt`). Only a good result is kept for the next start: a poor one may be of a busy moment.

At its start and its end the change is the picture that stands there. `LookNetTest` checks that. After a change to a recipe,
look at the way as well: a net is laid along the crest of the glow and the upper fold of the silk.

## The hue of a title

On the page of a film or a show the picture takes the hue of that title and gets its own back after it (`LookTint.kt`). That is
not another look: the surface and every picture stay as they are. For the moving picture the graphics chip mixes the table
with its colors some fourteen times in 0.9 s (`look_mix.frag`), and the picture is then drawn as before. The still picture is drawn through a
color filter that comes closest to the same change. Only the twelve hues of the settings are used, so what
`LookColorsTest` says about text counts here too.

## The light of the introduction

In the introduction a pattern comes out of a place on the screen and spreads, or goes back into it (`LookLight.kt`). For the
opening every look has one more shape, `open`, that lies over the whole screen. `glide.mjs` makes it from the same recipe,
with only a net and a far pattern: no screen stands still in it, so there is no `open` still picture. Ribbed glass has no
files for it either, there the light behind the glass rises.

`LookLight.kt` says what there is in every picture and has no graphics in it. `LookLightDrawing.kt` draws that from back to
front: what lies at the back as always, and over it each look in the circle of its front (`look_front.frag`), first its
pattern and then its page where the pattern was not. A stencil sees to it that a pixel is mixed only once. Another color of
the same pattern is one drawing with two color lists.

Before its first picture the app draws the heaviest one a few times where nobody sees it, two looks over the whole screen,
and takes the time (`LookLightRenderer.kt`):

| Time on the graphics chip | What the device gets |
| --- | --- |
| up to 8 ms at 1920 x 1080 | everything, and up to three patterns at once when keys come quickly |
| up to 8 ms at 960 x 540 | the same on a surface of that size, with at most two patterns at once |
| up to 20 ms at 960 x 540 | every second picture, no bright edge, and in the light theme no evening first |
| more | no light: the still pictures with a short fade |

A device with little memory begins at the second row. The light has its own thread and its own surface, which are gone a
moment after the introduction is.

## What is where

| File | What it does |
| --- | --- |
| `shapes.mjs` | Calculates the shape and light of each look. The formulas of the prototype. |
| `color.mjs` | The color lists in OKLCH. `LookColors.kt` has the same maths: change both. |
| `glide.mjs` | The nets and the far patterns for the change from one picture to another. |
| `pattern.mjs` | The file format, explained at the top. `LookPainter.kt` reads it. |
| `paint.mjs` | Colors a pattern the way the app does, for `check.mjs`. |
| `png.mjs` | Reads and writes PNG. |

A pattern is two or three smooth planes at a lower resolution. Silk and ribbed glass: lightness around the page, place in
the color list, and share of the color. Glow: place in the color list, and how much grain there is. The grain itself is one
tile of 256 by 256, `grain.tile`. The app draws straight lines between the values, looks the color up in a table and adds a
dither smaller than one step of the screen, so dark gradients show no stripes.
