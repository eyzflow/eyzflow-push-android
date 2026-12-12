package com.eyzflow.push

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReportingTest {
    private val reported = mutableListOf<EYZFlowPushException>()

    @Test
    fun libraryErrorsAreReportedAsTheyAre() = runTest {
        val error = EYZFlowPushException.Unauthorized(null)
        reportingErrors({ reported += it }) { throw error }
        assertEquals(listOf<EYZFlowPushException>(error), reported)
    }

    @Test
    fun otherErrorsAreWrappedInsteadOfEndingTheProcess() = runTest {
        reportingErrors({ reported += it }) { throw IllegalArgumentException("bad header") }
        assertEquals(1, reported.size)
        assertTrue(reported[0] is EYZFlowPushException.Unexpected)
        assertTrue(reported[0].cause is IllegalArgumentException)
    }

    @Test
    fun aFailingErrorHandlerIsContained() = runTest {
        reportingErrors({ throw IllegalStateException("app handler broke") }) { throw EYZFlowPushException.NotSignedIn() }
        reportingErrors(null) { throw RuntimeException("nobody listening") }
    }

    @Test
    fun cancellationIsNotAnError() = runTest {
        try {
            reportingErrors({ reported += it }) { throw CancellationException("stopped") }
            fail("expected the cancellation to pass through")
        } catch (_: CancellationException) {
        }
        assertTrue(reported.isEmpty())
    }

    @Test
    fun successReportsNothing() = runTest {
        reportingErrors({ reported += it }) { }
        assertTrue(reported.isEmpty())
    }
}
