package dev.sluide.editors.core.code

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.ViewActivity
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.layout.Region
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The locks and activities that extensions add to a code view; how the view shows them is `CodeEditorExtensionsUiTest`'s. */
class CodeViewAdditionsTest {
    @Test
    fun `status items show in order, the bar shows only while it has items, closing twice is harmless`() {
        val bar = StatusBar()
        val first = Region()
        val second = Region()
        assertFalse(bar.isVisible)
        assertFalse(bar.isManaged)

        val one = bar.add(first)
        val two = bar.add(second)
        assertEquals(listOf<Node>(first, second), bar.children.toList())
        assertTrue(bar.isVisible && bar.isManaged)

        one.close()
        one.close()
        assertEquals(listOf<Node>(second), bar.children.toList())
        assertTrue(bar.isVisible, "the second is still there")
        two.close()
        assertFalse(bar.isVisible)
        assertFalse(bar.isManaged)
    }

    @Test
    fun `trailing toolbar items go to the right end of the row, all items stay in the order added`() {
        val wrap = Region()
        val toolbar = ToolbarItems(ownRow = true, own = listOf(wrap))
        val first = Region()
        val right = Region()
        val last = Region()
        val farRight = Region()
        val row = checkNotNull(toolbar.row)
        val own = row.leading.single() as? ToolbarGroup
        assertEquals(listOf<Node>(wrap), own?.fullNodes, "the view's own controls as group 1, before any item")

        toolbar.add(listOf(first))
        val trailing = toolbar.add(listOf(right), trailing = true)
        toolbar.add(listOf(last))
        toolbar.add(listOf(farRight), trailing = true)

        assertEquals(listOf<Node>(checkNotNull(own), first, last), row.leading.toList())
        assertEquals(listOf<Node>(right, farRight), row.trailing.toList())
        assertEquals(listOf<Node>(first, right, last, farRight), toolbar.items.toList())
        trailing.close()
        assertEquals(listOf<Node>(farRight), row.trailing.toList())
        assertEquals(listOf<Node>(checkNotNull(own), first, last), row.leading.toList())
        toolbar.add(listOf(right))
        assertEquals(
            listOf<Node>(checkNotNull(own), first, last, right),
            row.leading.toList(),
            "added again, not trailing",
        )
        val contributed = ToolbarGroup(listOf(Region()))
        toolbar.add(listOf(contributed))
        assertSame(contributed, row.leading.last(), "a contributed group goes into the row as it is, a group")
    }

    @Test
    fun `an embedded view has no row and leaves its own controls to the embedding view's toolbar`() {
        val wrap = Region()

        val toolbar = ToolbarItems(ownRow = false, own = listOf(wrap))

        assertNull(toolbar.row)
        assertNull(wrap.parent, "not taken into a group")
    }

    @Test
    fun `locks are held until all are closed, closing one twice changes nothing`() {
        var changes = 0
        val locks = EditLocks { changes++ }

        val first = locks.lock()
        val second = locks.lock()
        assertTrue(locks.held)
        assertEquals(1, changes, "told when the first is taken")

        first.close()
        first.close()
        assertTrue(locks.held, "the second is still open")
        second.close()
        assertFalse(locks.held)
        assertEquals(2, changes, "told when the last is closed")
    }

    @Test
    fun `read-only locks count as locks, refuse saving and mark until all are closed`() {
        var changes = 0
        val locks = EditLocks { changes++ }

        val plain = locks.lock()
        val first = locks.readOnlyLock()
        val second = locks.readOnlyLock()
        assertTrue(locks.readOnlyHeld)
        assertTrue(locks.readOnlyMarked.value)
        assertEquals(1, changes, "the plain lock came first")

        first.close()
        first.close()
        assertTrue(locks.readOnlyMarked.value, "the second is still open")
        second.close()
        assertFalse(locks.readOnlyHeld)
        assertFalse(locks.readOnlyMarked.value)
        assertTrue(locks.held, "the plain lock is still held")
        plain.close()
        assertEquals(2, changes)

        locks.readOnlyLock().close()
        assertEquals(4, changes, "a read-only lock tells the change like any lock")
    }

    @ParameterizedTest
    @CsvSource(
        "'', NONE",
        "NONE NONE, NONE",
        "NONE FAILED, FAILED",
        "FAILED RUNNING, RUNNING",
        "RUNNING NONE, RUNNING",
    )
    fun `running wins over failed, failed over none`(
        activities: String,
        combined: ViewActivity,
    ) {
        val list = activities.split(' ').filter { it.isNotEmpty() }.map(ViewActivity::valueOf)
        assertEquals(combined, combinedActivity(list))
    }

    @Test
    fun `the combined activity follows the added ones until they are unsubscribed or the view is disposed`() {
        val activities = ViewActivities()
        val first = SimpleObjectProperty(ViewActivity.FAILED)
        val second = SimpleObjectProperty(ViewActivity.NONE)

        val firstSubscription = activities.add(first)
        val secondSubscription = activities.add(second)
        assertEquals(ViewActivity.FAILED, activities.activity.value)
        second.set(ViewActivity.RUNNING)
        assertEquals(ViewActivity.RUNNING, activities.activity.value)

        secondSubscription.unsubscribe()
        assertEquals(ViewActivity.FAILED, activities.activity.value)
        secondSubscription.unsubscribe()
        assertEquals(ViewActivity.FAILED, activities.activity.value, "unsubscribing twice is harmless")

        activities.dispose()
        first.set(ViewActivity.RUNNING)
        assertEquals(ViewActivity.FAILED, activities.activity.value, "no longer followed")
        firstSubscription.unsubscribe()
        activities.add(SimpleObjectProperty(ViewActivity.RUNNING))
        assertEquals(ViewActivity.FAILED, activities.activity.value, "added after dispose: ignored")
    }
}
