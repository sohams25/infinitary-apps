package com.getinfinitary.kit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** INF-3110 on the iPhone: a swipe starting on a body's own sideways control stays the body's, so the page's report must be read exactly and refused when it is not rectangles. */
class PhoneCardClaimsTest {
    @Test fun aTouchInsideAReportedBoxIsClaimedAndOneOutsideIsNot() {
        val claims = PhoneCardClaims.read("[[16,120,300,24],[40,400,200,160]]")!!
        assertTrue(claims.holds(16.0, 120.0))
        assertTrue(claims.holds(315.9, 143.9))
        assertFalse("The right and bottom edges are outside", claims.holds(316.0, 130.0))
        assertFalse(claims.holds(100.0, 144.0))
        assertTrue(claims.holds(100.0, 500.0))
        assertFalse(PhoneCardClaims.none.holds(0.0, 0.0))
    }

    @Test fun aReportThatIsNotAListOfFourNumberBoxesIsRefused() {
        assertNotNull(PhoneCardClaims.read("[]"))
        for (report in listOf("{}", "[[1,2,3]]", "[[1,2,3,4,5]]", "[[1,2,\"3\",4]]", "[1]", "not json")) assertNull(report, PhoneCardClaims.read(report))
        assertNull(PhoneCardClaims.read("[" + List(PhoneCardClaims.MAX_BOXES + 1) { "[0,0,1,1]" }.joinToString(",") + "]"))
        assertNotNull(PhoneCardClaims.read("[" + List(PhoneCardClaims.MAX_BOXES) { "[0,0,1,1]" }.joinToString(",") + "]"))
    }
}
