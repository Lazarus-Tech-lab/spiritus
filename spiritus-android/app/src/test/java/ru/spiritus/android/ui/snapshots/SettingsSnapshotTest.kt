package ru.spiritus.android.ui.snapshots

import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.StartupTestApp
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.SettingsSectionKind
import ru.spiritus.android.ui.settings.SettingsDevices
import ru.spiritus.android.ui.settings.SettingsHarness

/** #625: снимки «Настроек» и четырёх секций; телефон и планшет (портрет/ландшафт). Только с `-Psnapshots=1`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = StartupTestApp::class)
class SettingsSnapshotTest {
    @Before fun enabled() = Snapshots.requireEnabled()

    private fun shoot(device: Int) {
        val (label, q) = SettingsDevices.all[device]
        SettingsHarness(q).run {
            showSettingsTab()
            save("settings_main_$label")
            for (k in SettingsSectionKind.values()) {
                open(Dest.SettingsSection(k))
                save("settings_${k.name.lowercase()}_$label")
                back()
            }
        }
    }

    @Test fun phone() = shoot(0)
    @Test fun tabletPortrait() = shoot(1)
    @Test fun tabletLandscape() = shoot(2)
}
