package com.yuchun1108.cwaweather

import com.yuchun1108.cwaweather.data.RetryPolicy
import com.yuchun1108.cwaweather.data.RetryPolicy.Next
import com.yuchun1108.cwaweather.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {
    @Test fun backgroundNetworkErrorRetriesQuietlyBeforeShowingOffline() {
        for (attempt in 0 until RetryPolicy.QUIET_RETRIES) {
            assertTrue(RetryPolicy.quiet(manual = false, attempt))
            assertEquals(Next.RETRY, RetryPolicy.next(Status.NETWORK, manual = false, attempt))
        }
        assertFalse(RetryPolicy.quiet(manual = false, RetryPolicy.QUIET_RETRIES))
        assertEquals(Next.DONE, RetryPolicy.next(Status.NETWORK, manual = false, RetryPolicy.QUIET_RETRIES))
    }

    @Test fun manualRefreshShowsOfflineAndRetriesWhenOnline() {
        assertFalse(RetryPolicy.quiet(manual = true, 0))
        assertEquals(Next.RETRY_WHEN_ONLINE, RetryPolicy.next(Status.NETWORK, manual = true, 0))
    }

    @Test fun otherResultsDoNotRetry() {
        for (status in Status.entries.filter { it != Status.NETWORK }) {
            assertEquals(Next.DONE, RetryPolicy.next(status, manual = false, 0))
            assertEquals(Next.DONE, RetryPolicy.next(status, manual = true, 0))
        }
    }
}
