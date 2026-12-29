package io.github.chenlongapps.modelatlas.ui.modellist

import io.github.chenlongapps.modelatlas.data.remote.atlas.LogoImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogoPrefetchQueueTest {
    private val images = List(30) { LogoImage("$it.svg", "$it", false) }

    @Test fun idleListDownloadsInOrderAndDeduplicatesAcrossCategories() {
        val queue = LogoPrefetchQueue(images + null + images.first(), listOf(images.last(), images.first().copy(sha256 = "extra")))
        queue.moveTo(0)
        val requests = generateSequence { queue.next() }.toList()
        assertEquals(images.map { it.sha256 } + "extra", requests.map { it.first.sha256 })
        assertEquals(false, requests.first().second)
        assertEquals(true, requests.last().second)
    }

    @Test fun jumpPrioritizesNearbyRowsThenWrapsAndPromotesDiskHits() {
        val queue = LogoPrefetchQueue(images, emptyList())
        queue.moveTo(0)
        assertEquals(images.first() to false, queue.next())
        queue.moveTo(29)
        assertEquals(images.last() to false, queue.next())
        assertEquals(images[1] to true, queue.next())
        while (queue.next() != null) Unit
        queue.moveTo(28)
        assertEquals(images[28] to false, queue.next())
        assertNull(queue.next())
    }
}
