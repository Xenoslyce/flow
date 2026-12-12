# Flow Ultra launcher studio

Compare the two proposals by slot. Each column in a family targets the same existing alias. Select one design per slot or keep the current launcher art. No selection has been applied to the app.

![Regular and backgroundless icon comparison](comparison.png)

[Full-size vector comparison](comparison.svg) · [GPT-6.2 Original](gpt-6.2-original/) · [GPT-6.3 Astra](gpt-6.3-astra/)

| Collection | Proofs at 32, 48, 64 and 96 px | Editable art | Android proposal |
| --- | --- | --- | --- |
| GPT-6.2 Original | [PNG](gpt-6.2-original/launcher.png) · [SVG](gpt-6.2-original/launcher.svg) | [Original SVG and PNG](gpt-6.2-original/artwork/) · [1024 px](gpt-6.2-original/transparent-1024/) | [Overlay](gpt-6.2-original/overlay/app/src/) · [Map](gpt-6.2-original/alias-map.json) |
| GPT-6.3 Astra | [PNG](gpt-6.3-astra/launcher.png) · [SVG](gpt-6.3-astra/launcher.svg) | [SVG and 1024 px PNG](gpt-6.3-astra/artwork/) | [Overlay](gpt-6.3-astra/overlay/app/src/) · [Map](gpt-6.3-astra/alias-map.json) |

The contact sheets use the XML layers with an illustrative 72-unit window on a 108-unit adaptive canvas. They simulate launcher masks, wallpaper and themed tint. The standalone foreground exports have transparent backgrounds. The concept boards document design intent. The XML and editable vectors are the review candidates.

## Pick by existing alias

Open either name to see the individual sizes. Slots 01–09 are adaptive. Slots 10–17 are outlined, backgroundless Cuscon vectors. These numbers are review shorthand only. Keep the shipped alias suffix as the stored preference.

| Slot | Launcher alias | GPT-6.2 Original | GPT-6.3 Astra |
| --- | --- | --- | --- |
| 01 | `.IconFlowRed` | [Ultra Swoosh](gpt-6.2-original/sizes/ultra_flow_red.svg) | [Ultra Orbit](gpt-6.3-astra/sizes/astra_flow_red.svg) |
| 02 | `.IconFlowLight` | [Ultra Light](gpt-6.2-original/sizes/ultra_flow_light.svg) | [Ultra Porcelain](gpt-6.3-astra/sizes/astra_flow_light.svg) |
| 03 | `.IconFlowPlay` | [Ultra Forward](gpt-6.2-original/sizes/ultra_flow_play.svg) | [Ultra Play](gpt-6.3-astra/sizes/astra_flow_play.svg) |
| 04 | `.IconAmoled` | [Ultra AMOLED](gpt-6.2-original/sizes/ultra_amoled.svg) | [Ultra AMOLED](gpt-6.3-astra/sizes/astra_amoled.svg) |
| 05 | `.IconMonochrome` | [Ultra Monochrome](gpt-6.2-original/sizes/ultra_monochrome.svg) | [Ultra Signal](gpt-6.3-astra/sizes/astra_monochrome.svg) |
| 06 | `.IconGhost` | [Ultra Ghost](gpt-6.2-original/sizes/ultra_ghost.svg) | [Ultra Ghost](gpt-6.3-astra/sizes/astra_ghost.svg) |
| 07 | `.IconDynamic` | [Ultra Material](gpt-6.2-original/sizes/ultra_dynamic.svg) | [Ultra Iris](gpt-6.3-astra/sizes/astra_dynamic.svg) |
| 08 | `.IconMaterialSky` | [Ultra Lean Badge](gpt-6.2-original/sizes/ultra_material_sky.svg) | [Ultra Flag](gpt-6.3-astra/sizes/astra_material_sky.svg) |
| 09 | `.IconMaterialMint` | [Ultra Segmented](gpt-6.2-original/sizes/ultra_material_mint.svg) | [Ultra Split](gpt-6.3-astra/sizes/astra_material_mint.svg) |
| 10 | `.IconExpressiveScallop` | [Cuscon Swoosh](gpt-6.2-original/sizes/ultra_expressive_scallop.svg) | [Cuscon Orbit](gpt-6.3-astra/sizes/astra_expressive_scallop.svg) |
| 11 | `.IconExpressiveSegmented` | [Cuscon Segmented](gpt-6.2-original/sizes/ultra_expressive_segmented.svg) | [Cuscon Split](gpt-6.3-astra/sizes/astra_expressive_segmented.svg) |
| 12 | `.IconExpressivePlay` | [Cuscon Forward](gpt-6.2-original/sizes/ultra_expressive_play.svg) | [Cuscon Play](gpt-6.3-astra/sizes/astra_expressive_play.svg) |
| 13 | `.IconExpressiveSky` | [Cuscon Lean Badge](gpt-6.2-original/sizes/ultra_expressive_sky.svg) | [Cuscon Flag](gpt-6.3-astra/sizes/astra_expressive_sky.svg) |
| 14 | `.IconExpressiveMint` | [Cuscon Ghost](gpt-6.2-original/sizes/ultra_expressive_mint.svg) | [Cuscon Ghost](gpt-6.3-astra/sizes/astra_expressive_mint.svg) |
| 15 | `.IconExpressiveCookie` | [Cuscon Speed](gpt-6.2-original/sizes/ultra_expressive_cookie.svg) | [Cuscon Speed](gpt-6.3-astra/sizes/astra_expressive_cookie.svg) |
| 16 | `.IconExpressiveOval` | [Cuscon Red](gpt-6.2-original/sizes/ultra_expressive_oval.svg) | [Cuscon Reverse](gpt-6.3-astra/sizes/astra_expressive_oval.svg) |
| 17 | `.IconExpressivePill` | [Cuscon Mono](gpt-6.2-original/sizes/ultra_expressive_pill.svg) | [Cuscon Mono](gpt-6.3-astra/sizes/astra_expressive_pill.svg) |

## Integration notes for Duet

Both proposals are isolated under this directory. Neither is an Android source set. The same target filenames are deliberate. Copying both complete overlays into one app would overwrite the first set of mipmaps. Use the reviewed slot choices only.

1. Confirm the current Ultra head and coordinate resource ownership. Diff the target files against the reviewed parent before integrating. Keep [AppIcons](../../../app/src/main/java/io/github/aedev/flow/util/AppIcons.kt), [manifest](../../../app/src/main/AndroidManifest.xml) and launcher controller semantics aligned. Keep all 17 suffixes in order and `.IconFlowRed` as default. Never toggle aliases on update or reset a selected icon.
2. Read the chosen row in its alias map. For both `main` and `nightly`, take the named file and its `_round` partner in `res/mipmap-anydpi-v26/`. For an adaptive entry also take its referenced foreground and monochrome drawables for each source set and the corresponding background color in main values. Keep only needed definitions. Standalone Cuscon rows carry their own path data. No opaque shape sits behind the mark. A launcher may still add a plate. Themed rendering is supported by the regular adaptive choices. The standalone Cuscon choices cannot promise system tint or identical masks everywhere.
3. For each chosen label append a string using the row's `new_label` and `label` in [main strings.xml](../../../app/src/main/res/values/strings.xml) immediately before the closing resources tag. Change only that row's string reference in AppIcons. Keep the original 6.2 `ultra_icon_labels.xml` as historical source here. Do not install that file separately. Leave all other locales and the nightly app name alone. The Astra proposal supplies its labels through the map only.
4. Record actual upstream file changes in the next available divergence log entry when integrating. This design branch adds fork-owned review material only. No upstream-owned file changes or app edits are part of this proposal.
5. Check the unchanged [alias tests](../../../app/src/test/java/io/github/aedev/flow/platform/LauncherAliasManifestTest.kt) alongside formatting and unit tests in approved fork CI. Use the [upgrade procedure](../upgrade-check.md) before distributing an installable build. Confirm each existing alias survives an update, only one entry launches the app, a restored choice remains selected, and the picker matches the launcher. Inspect the real circular picker, icon masks, light and dark wallpaper, themed mode, nightly badges and the target launcher. No local Android build is required to review the art.

## What was checked

- All 144 supplied artwork, map and resource files match the original icon package byte for byte. The third, earlier concept sheet is included separately. The original staging helper is deliberately outside the proposal.
- Both maps match declaration order, default, old labels and normal and round references. Each overlay covers 68 destinations across the two source sets. The 211 resource XML files parse. The referenced adaptive layers and colors exist. The 34 large PNG foregrounds are RGBA with transparent margins.
- Sampled path extents include group transforms and half the stroke at 301 samples per segment. On a 108-unit canvas, Astra's adaptive layers reach at most 31.95 units from center, inside the 33-unit safe radius. The unmodified Original nightly foreground reaches 34.62. If retaining it, move the badge and crescent together toward (71, 71) in a follow-up and inspect the result. The Original is preserved here. [Adaptive icon geometry](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)
- Android resource compilation, upgrade, OEM masking, dynamic tint and actual device behavior remain unverified. No runtime code, manifest component, settings value or build configuration is changed.
