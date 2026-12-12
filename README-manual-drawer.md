# Manual and color-aware drawer layout

Base: Lawnchair nightly commit 781622d87d5b594a5e383b6a05e457a3b5ccc1c3.

- Settings → App drawer → **Arrange by color** automatically enables manual ordering and arranges the existing grid. The local algorithm samples actual launcher-rendered icon artwork (including icon packs and themed icons), extracts perceptual OKLab color palettes, tries multiple hue gradients and grid traversals, then improves horizontal and vertical color continuity. Neutral colors are grouped by lightness and colorful accents are weighted by coverage. Folder palette estimates use up to four preview apps. No data is sent to an external service.
- While automatic arrangement is active, changes to the icon list, artwork or column count can recalculate the layout. The first actual manual move saves the resulting order and switches back to stable manual placement. Tap Arrange by color again to regenerate it.
- With **Manual app order** enabled, touch and hold an app or folder and drag it directly. No separate edit mode. Release a stationary long press to show the original app/folder menu. Turn manual order off to restore normal alphabetical drawer behavior, including dragging apps to the home screen.
- This applies to the personal regular grid, not work/private profiles, search results or automatic category folders. No changes to icon rendering or folder contents. New apps in manual mode are appended in the default order. Hidden entry keys are retained. No blank-cell layout.

## Validation

Standalone logic checks:
```sh
kotlinc lawnchair/src/app/lawnchair/allapps/DrawerColorLayout.kt tools/manual-drawer-test/DrawerColorLayoutTest.kt -include-runtime -d /tmp/drawer-color-test.jar
java -jar /tmp/drawer-color-test.jar
```
The existing manual ordering test is unchanged. UI, palette extraction on actual Android devices, and drag behavior still require device testing.
