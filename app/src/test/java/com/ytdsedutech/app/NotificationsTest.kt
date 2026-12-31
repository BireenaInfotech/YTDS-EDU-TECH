package com.ytdsedutech.app

import com.ytdsedutech.app.domain.model.AppNotification
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationsTest {
    private fun item(time: Long) = AppNotification("n$time", "announcement", "T", "", null, time)
    private val items = listOf(item(10), item(30), item(20))
    private fun ids(seen: Long?, announced: Long?) = itemsToAnnounce(items, seen, announced).map { it.id }

    @Test fun firstCheckAnnouncesNothing() = assertEquals(emptyList<String>(), ids(null, null))

    @Test fun announcesOnlyWhatIsNewerThanSeenAndAnnounced() {
        assertEquals(listOf("n30", "n20"), ids(10, null))
        assertEquals(listOf("n30", "n20"), ids(null, 10))
        assertEquals(listOf("n30"), ids(10, 20))
        assertEquals(emptyList<String>(), ids(30, 10))
        assertEquals(listOf("n30", "n20", "n10"), ids(null, 0))
    }
}
