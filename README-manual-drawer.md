# Manual app drawer order

Source base: the supplied Lawnchair nightly ZIP (commit `781622d87d5b594a5e383b6a05e457a3b5ccc1c3`).

## Usage

1. Lawnchair settings → App drawer → regular app list layout → **Manual app order**.
2. Open the personal app drawer, long-press an app or a user-created drawer folder, then choose **Edit app layout**.
3. Long-press and drag icons to rearrange them within the existing grid. Neighboring icons shift; empty slots and drag-to-create-folder are not implemented.
4. Press Back to end editing. Order is saved when each drag finishes. Normal long-press behavior is restored outside the editing session.
5. Switch Manual app order off to return to alphabetical sorting. Re-enable it to restore the saved custom order.

The manual ordering is scoped to the personal app drawer, not search results, work profile, private space or the automatically categorized layout. New entries are appended in their existing default order; hidden app/folder order keys are retained. Folder contents are unchanged by this feature. The custom order is stored locally using component/user keys and drawer-folder IDs, not display labels. The fast scroller uses position-based sections while manual ordering is enabled. English and Korean labels are provided.

## Validation

The standalone Kotlin ordering logic test can run without Android tooling:

```sh
kotlinc lawnchair/src/app/lawnchair/allapps/DrawerManualOrder.kt tools/manual-drawer-test/DrawerOrderTest.kt -include-runtime -d /tmp/drawer-order-test.jar
java -jar /tmp/drawer-order-test.jar
```

Eight checks passed in the modification environment. Full Android compilation and device testing were not completed. Gradle wrapper 9.9.4 could not download in the offline environment, and the supplied ZIP has an empty `platform_frameworks_libs_systemui` git submodule. For a real build, use a git checkout of the same commit with its submodules initialized and copy/apply the modified files into it, or restore the matching submodule to the extracted source. The original Gradle/SDK versions and APK variants are unchanged. Example build command from the repository root:

```sh
./gradlew assembleLawnWithQuickstepGithubDebug
```

The source expects Java 21, Android SDK 37 minor API 2, and Build Tools 37.0.0, plus the Gradle and Maven dependencies. The debug variant uses a different application ID from the nightly release; official release signing keys are not included. Test using a secondary launcher before switching your default launcher.
