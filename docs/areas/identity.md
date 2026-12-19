# Identity and design

Status: Bioluminescence identity shipped in v2.2.0 (#210) across `app/phone`, `app/tv`, the branding assets, and `site/`. Open: matching Material You dynamic colours and animations across newer player UI ([#1221](https://github.com/midasvo/ephyra/issues/1221)). As of 2026-12-19 (`main`).

## Start here

- Design specification: [docs/identity/VISION.md](../identity/VISION.md). Quote its principles in reviews; do not invent colours outside its tables.
- Colour tokens: [`core/.../theme/Color.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/Color.kt) (`ColorLight`, `ColorDark`), [`EphyraColor.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/EphyraColor.kt), and [`core/src/main/res/values/colors.xml`](../../core/src/main/res/values/colors.xml).
- Typography and shapes: [`EphyraFont.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/EphyraFont.kt) (`OutfitFamily`, `core/src/main/res/font/outfit.ttf`), plus `Type.kt`, `Shape.kt`, `Color.kt`, and `Theme.kt` in both `app/phone` and `app/tv`.
- Shared CE components and motion: [`core/.../presentation/ephyra/`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/) (`EphyraMotion`, `Glow`, `SeekBarSegments`, `Specks`, `ErrorShake`, `EphyraAvatar`).
- TV focus styling: [`app/tv/.../ce/ui/focus/EphyraFocus.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/ce/ui/focus/EphyraFocus.kt).
- Icons, banners, and store graphics: [`images/branding/ephyra/make-ephyra.sh`](../../images/branding/ephyra/make-ephyra.sh). Website tokens: [`site/style.css`](../../site/style.css).
- Test fast: `./gradlew :core:testLibreDebugUnitTest --tests '*EphyraAvatarTest' --tests '*SeekBarSegmentsTest'`.

## What it does

`ColorLight` and `ColorDark` in `core/.../theme/Color.kt` define the Material 3 colour roles (`primary` `#4FD8F0` dark / `#007A8E` light, `tertiary` `#B9A3FF` dark / `#6B4FD1` light, `surface` `#070B16` dark / `#F3FBFF` light). `app/phone/.../theme/Color.kt` maps both into `lightScheme` and `darkScheme`; `app/tv/.../theme/Color.kt` maps `ColorDark` into `darkScheme` and `darkSchemeTv` (TV has no light scheme and no dynamic colour). `FindroidTheme` in `app/phone/.../theme/Theme.kt` defaults `dynamicColor` to `false`, matching `AppPreferences.dynamicColors` (`pref_dynamic_colors`, default `false`). `app/tv/.../theme/Theme.kt` paints its root `Box` with `MaterialTheme.colorScheme.surface`.

`EphyraColor` (`core/.../theme/EphyraColor.kt`) holds the brand values outside Material's scheme: `glow` (`0x734FD8F0`, 45 % alpha), `glowTv` (`0x8C4FD8F0`, 55 % alpha), `pale` (`0xFFE4FBFF`), and `scrimOverArtTop` / `scrimOverArtBottom` (`0x1A000000` / `0x99000000`). XML view resources mirror the primary, secondary, and neutral tokens in `core/src/main/res/values/colors.xml`, and `app/phone/src/main/res/drawable/ephyra_scrubber.xml` draws the player scrubber halo as a 32 dp radial gradient over a 12 dp `#4FD8F0` dot.

`EphyraFont.kt` declares `OutfitFamily` from the bundled variable font `core/src/main/res/font/outfit.ttf` (110,884 bytes) in `Medium`, `SemiBold`, and `Bold`. `app/phone/.../theme/Type.kt` applies `OutfitFamily` to `displayLarge`, `displayMedium`, `headline*`, and `title*`, leaving `displaySmall`, `body*`, and `label*` at Material 3 defaults. `app/tv/.../theme/Type.kt` applies `OutfitFamily` to `displayLarge`, `displayMedium`, `displaySmall`, `headline*`, and `title*`, and defines larger `body*` and `label*` styles without changing `fontFamily`. Both `Shape.kt` files use rounded corners of `8` / `12` / `16` / `24` / `28` dp (`extraSmall` through `extraLarge`).

`core/.../presentation/ephyra/` contains the shared identity helpers:
- `EphyraMotion` defines `DURATION_SHORT = 200`, `DURATION_MEDIUM = 350`, `DURATION_LONG = 700`, `DURATION_GLOW_OUT = 150`, `EasingEnter`, `EasingExit`, `EasingStandard`, and `EnterDrift = 8.dp`. `ephyraScreenTransition()` pairs a vertical fade-and-drift enter with a fade-only exit (`NavigationRoot.kt`). `reducedMotion()` reads Compose's `MotionDurationScale`, and `backdropCrossfadeMillis()` returns `0` when reduced motion is active.
- `Modifier.ephyraGlow` draws a blurred `BlurMaskFilter` outline behind its content when `enabled` is true; `glowEnabled(surface)` returns `surface.luminance() <= 0.5f` so light themes skip the glow. Phone uses `ephyraGlow` on `DownloadProgressButton` and the `CastPlayer` seek thumb. On TV, `EphyraFocus.kt` defines `ephyraFocusedBorder`, `ephyraButtonBorder`, `EphyraFocusGlowAlpha = 0.55f`, and `ephyraFocusedGlow()` (20 dp elevation), while `TvSeekBar.kt` draws its own 20 dp `BlurMaskFilter` halo.
- `seekBarSegments` and `ColorScheme.seekBarSegmentColor` in `SeekBarSegments.kt` clamp media segment ranges to the runtime (dropping `UNKNOWN`) and map them to `secondary` (`INTRO`), `onSecondaryContainer` (`RECAP`), `onSurfaceVariant` (`OUTRO`), `outline` (`PREVIEW`), and `error` (`COMMERCIAL`). Phone (`SegmentTimeBar.kt`), Cast (`CastPlayer.kt`) and TV (`TvPlayerScreen.kt` for the ranges, `TvSeekBar.kt` for the colours) all use them. An `UNKNOWN` segment still has a colour (`outlineVariant`), but no bar draws one.
- `drawSpecks` in `Specks.kt` draws deterministic circles (`Random(seed)`) alternating `primary` and `tertiary`, with optional vertical drift over `SPECK_LOOP_MILLIS = 20_000`. It is used only on `EmptyState.kt` (phone) and `ScreensaverScreen.kt` (TV).
- `Modifier.errorShake` (`ErrorShake.kt`) runs a shrinking sideways shake (`10`, `-8`, `5`, `-3`, `0` dp, 50 ms each) on rejected PINs/patterns (`PatternGrid.kt`, `PinDialog.kt`, `TvPinPad.kt`), disabled under `reducedMotion()`.
- `EphyraAvatar` (`EphyraAvatar.kt`) renders a user's profile picture over deterministic initials (`avatarColorIndex` matches `UUID.hashCode()` for dashed lowercase Jellyfin ids so users keep their colours after #773), with optional `current` check and `locked` PIN badges. Both `app/phone/.../UserAvatar.kt` and `app/tv/.../UserAvatar.kt` wrap it.

`images/branding/ephyra/make-ephyra.sh` generates the SVG sources, Android VectorDrawables (`android/drawable/`, `android/mipmap-anydpi/`, `android/mipmap-xhdpi/`), and, when `BROWSER` points to Chromium, the PNGs for stores and README. `site/style.css` mirrors the dark and light tokens from `VISION.md` §3, loads `Outfit`, and disables `--glow` under `prefers-color-scheme: light`.

## Where the code is

| Path | What |
|---|---|
| [`docs/identity/VISION.md`](../identity/VISION.md) | Agreed Bioluminescence rules, token tables, type/shape/motion specs |
| [`core/.../theme/Color.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/Color.kt) | `ColorLight` and `ColorDark` source of truth (plus legacy unused `Yellow`) |
| [`core/.../theme/EphyraColor.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/EphyraColor.kt) | `glow`, `glowTv`, `pale`, `scrimOverArtTop`, `scrimOverArtBottom` |
| [`core/.../theme/EphyraFont.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/theme/EphyraFont.kt), [`core/src/main/res/font/outfit.ttf`](../../core/src/main/res/font/outfit.ttf) | `OutfitFamily` and the bundled variable font file |
| [`core/src/main/res/values/colors.xml`](../../core/src/main/res/values/colors.xml) | XML mirror of primary, secondary, and neutral colour tokens |
| [`core/.../ephyra/EphyraMotion.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/EphyraMotion.kt), [`ErrorShake.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/ErrorShake.kt) | Motion durations/easings, `ephyraScreenTransition()`, `reducedMotion()`, `errorShake()` |
| [`core/.../ephyra/Glow.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/Glow.kt), [`Specks.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/Specks.kt) | `Modifier.ephyraGlow`, `glowEnabled()`, and `drawSpecks()` |
| [`core/.../ephyra/SeekBarSegments.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/SeekBarSegments.kt), [`EphyraAvatar.kt`](../../core/src/main/java/dev/jdtech/jellyfin/core/presentation/ephyra/EphyraAvatar.kt) | Shared seek-bar segment mapping/colours and deterministic profile avatar |
| [`app/phone/.../theme/Theme.kt`](../../app/phone/src/main/java/dev/jdtech/jellyfin/presentation/theme/Theme.kt), `Color.kt`, `Type.kt`, `Shape.kt` | Phone Material 3 theme (`FindroidTheme`, `dynamicColor = false` default) |
| [`app/tv/.../theme/Theme.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/presentation/theme/Theme.kt), `Color.kt`, `Type.kt`, `Shape.kt` | TV dark-only theme (`MaterialTheme` and `MaterialThemeTv`) |
| [`app/tv/.../ce/ui/focus/EphyraFocus.kt`](../../app/tv/src/main/java/dev/jdtech/jellyfin/ce/ui/focus/EphyraFocus.kt) | `ephyraFocusedBorder`, `ephyraButtonBorder`, `EphyraFocusGlowAlpha`, `ephyraFocusedGlow` |
| [`app/phone/src/main/res/drawable/ephyra_scrubber.xml`](../../app/phone/src/main/res/drawable/ephyra_scrubber.xml), [`app/phone/.../utils/SegmentTimeBar.kt`](../../app/phone/src/main/java/dev/jdtech/jellyfin/utils/SegmentTimeBar.kt) | View-player scrubber halo and seek-bar segment painting |
| [`images/branding/ephyra/make-ephyra.sh`](../../images/branding/ephyra/make-ephyra.sh) | Generator for SVGs, Android launcher/banner drawables, and PNGs |
| [`site/style.css`](../../site/style.css) | Website CSS tokens matching `VISION.md` §3 to §6 |

## Rules

- Follow [docs/identity/VISION.md](../identity/VISION.md): `primary` is only for things that are alive or actionable now (progress, seek bar, downloads in flight, TV focus, Play); `tertiary` is only for user-claimed state (favourite, watched, rating).
- Keep glow limited to the three places in `VISION.md` §6 (TV focus ring, seek bar thumb while controls are visible, download progress rings while in flight), and disabled in light theme (`glowEnabled(surface)`).
- Keep `dynamicColor` defaulting to `false` in `FindroidTheme` and `AppPreferences.dynamicColors`, while keeping the opt-in setting on phone. TV never enables dynamic colour.
- Use `MaterialTheme.colorScheme.primary.copy(alpha = ...)` when passing glow colours so dynamic colour is followed when opted in (`Glow.kt`).
- A helper in `core/.../ephyra/` takes its colours as parameters and does not read `MaterialTheme` itself: `ephyraGlow(color)`, `glowEnabled(surface)`, `drawSpecks(primary, tertiary)`, `EphyraAvatar(colors)`. The apps pass the scheme's values in, which is what makes them follow dynamic colour. `seekBarSegmentColor` is the one exception: it is an extension on `ColorScheme`.
- Every animation has a still form under reduced motion. Ask `reducedMotion()` before starting one (`errorShake` does), and use `backdropCrossfadeMillis()` for a backdrop crossfade instead of `EphyraMotion.DURATION_LONG`.
- Keep launcher icons, monochrome silhouette, and TV banner generated from `images/branding/ephyra/make-ephyra.sh` rather than editing generated files by hand.

## How to test it

Unit tests (no device):

```bash
./gradlew :core:testLibreDebugUnitTest --tests '*EphyraAvatarTest' --tests '*SeekBarSegmentsTest'
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
```

If you change `CastPlayer.kt` or other shared Cast UI, also compile `proprietary`:

```bash
./gradlew :app:phone:compileProprietaryDebugKotlin
```

**What unit tests do not cover:**
- Actual halo rendering, blur clipping, and contrast on dark/light themes, OLED/HDR panels, or dynamic-colour wallpapers.
- Reduced-motion behaviour with system animator duration scale set to 0.
- SVG/PNG output of `images/branding/ephyra/make-ephyra.sh` (requires bash, `awk`, and Chromium for PNGs) and `site/style.css` rendering.

## Before a PR

```bash
./gradlew ktfmtCheck
./gradlew :core:testLibreDebugUnitTest --tests '*EphyraAvatarTest' --tests '*SeekBarSegmentsTest'
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
```

For colour, glow, typography, or motion changes, compare screenshots on both dark and light themes (phone) and TV focus states.

## Decisions and history

- [#171](https://github.com/midasvo/ephyra/issues/171): Ephyra icon set and `make-ephyra.sh`.
- [#210](https://github.com/midasvo/ephyra/issues/210) (sub-issues #212 to #221): Bioluminescence identity specification (`VISION.md`), colour tokens, dynamic colour off by default, shapes, Outfit font, violet semantics, glow modifier, motion tokens, specks, and screenshots.
- [#240](https://github.com/midasvo/ephyra/issues/240): `site/style.css` aligned to the identity tokens.
- [#245](https://github.com/midasvo/ephyra/issues/245), [#773](https://github.com/midasvo/ephyra/issues/773): `EphyraAvatar` deterministic colours kept stable across the `UUID` to `UserId` migration.
- [#271](https://github.com/midasvo/ephyra/issues/271), [#681](https://github.com/midasvo/ephyra/issues/681): shared seek-bar segment colours (`SeekBarSegments.kt`).
- [#299](https://github.com/midasvo/ephyra/issues/299): `errorShake` and lock badge colour on `EphyraAvatar`.

## Pitfalls

- **Glow is clipped by any ancestor that clips bounds.** `Modifier.ephyraGlow` and `ephyraFocusedGlow` draw outside the element's bounds (`Glow.kt`). In `app/tv/.../ce/presentation/main/MainScreen.kt`, extra padding keeps the first focused card's halo from being cut off.
- **TV focus ring inside clipping parents.** Pass `inside = true` to `ephyraFocusedBorder` when a parent clips children (such as settings groups), or the outward 2 dp ring disappears.
- **`Yellow` in `core/.../theme/Color.kt` is not a token.** `val Yellow = Color(0xFFF2C94C)` is left over from upstream, nothing uses it and `VISION.md` has no yellow. Ratings are `tertiary`.
- **Phone `Type.kt` leaves `displaySmall` at the M3 default (Roboto).** Only `displayLarge`, `displayMedium`, `headline*`, and `title*` use `OutfitFamily`, whereas TV `Type.kt` sets `displaySmall` to Outfit Bold 36 sp too. `VISION.md` §4 has no row for `displaySmall`, so neither is wrong; use `displayMedium` on phone for an Outfit display size.
- **`TvSeekBar` does not use `Modifier.ephyraGlow`.** It draws its own 20 dp `BlurMaskFilter` halo directly, so changes to `Glow.kt` do not affect the TV player seek bar.
- **Hard-coded glow colour bypasses dynamic colour.** Pass `MaterialTheme.colorScheme.primary.copy(alpha = EphyraColor.glow.alpha)` (as `CastPlayer.kt` does) rather than `EphyraColor.glow` directly, or dynamic colour users keep a cyan halo.
- **Text on artwork must use white, not `onSurface`.** In dark theme `onSurface` is pale cyan (`#E4FBFF`) and tints backdrops (`VISION.md` §3.4).
- **The comment on `glowEnabled` is out of date.** It says `core` has no Material 3 dependency. It has one (`SeekBarSegments.kt` imports `ColorScheme`); `glowEnabled` takes the surface colour as a parameter like the other helpers here.
