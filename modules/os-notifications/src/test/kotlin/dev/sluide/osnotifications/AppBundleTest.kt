package dev.sluide.osnotifications

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

class AppBundleTest {
    @ParameterizedTest
    @CsvSource(
        "/Applications/Thoreau.app, dev.sluide.ide, true",
        "/Volumes/Thoreau/Thoreau.app, dev.sluide.ide, true",
        "/Applications/Thoreau.app, , false",
        // The java launcher of some JDKs carries an identifier of its own; its folder is no app.
        "/Library/Java/JavaVirtualMachines/jdk-25.jdk/Contents/Home/bin, net.java.openjdk.java, false",
        "/Applications/Thoreau.application, dev.sluide.ide, false",
        ", dev.sluide.ide, false",
    )
    fun `only an app bundle with an identifier counts`(
        path: String?,
        identifier: String?,
        expected: Boolean,
    ) {
        assertEquals(expected, isAppBundle(path, identifier))
    }
}
