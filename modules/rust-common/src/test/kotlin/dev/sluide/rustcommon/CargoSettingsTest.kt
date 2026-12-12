package dev.sluide.rustcommon

import dev.sluide.settings.SettingsStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CargoSettingsTest {
    @TempDir
    lateinit var dir: Path

    private val store by lazy { SettingsStore(dir.resolve("settings.properties")) }

    @Test
    fun `the path is none by default, stored trimmed under its key and read again`() {
        val setting = CargoSettings(store)
        assertNull(setting.path)

        setting.apply("  /opt/rust/bin/cargo ")

        assertEquals("/opt/rust/bin/cargo", setting.path)
        assertEquals("/opt/rust/bin/cargo", store.load()["rust.cargo.path"])
        assertEquals("/opt/rust/bin/cargo", CargoSettings(store).path)
    }

    @Test
    fun `an empty path means none and is kept as typed otherwise, found or not`() {
        val setting = CargoSettings(store)
        setting.apply("/does/not/exist/cargo")
        assertEquals("/does/not/exist/cargo", setting.path)

        setting.apply("   ")

        assertNull(setting.path)
        assertNull(CargoSettings(store).path)
    }

    @Test
    fun `listeners hear a change once with the new path, not an unchanged one and not after closing`() {
        val setting = CargoSettings(store)
        val heard = mutableListOf<String?>()
        val subscription = setting.onChange { heard += it }

        setting.apply("/a/cargo")
        setting.apply(" /a/cargo ")
        setting.apply("")
        subscription.close()
        setting.apply("/b/cargo")

        assertEquals(listOf<String?>("/a/cargo", null), heard)
    }

    @Test
    fun `a blank stored path means none`() {
        store.update(mapOf("rust.cargo.path" to "   "))

        assertNull(CargoSettings(store).path)
    }
}
