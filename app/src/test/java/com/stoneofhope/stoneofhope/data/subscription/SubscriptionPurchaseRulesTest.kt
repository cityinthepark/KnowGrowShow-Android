package com.stoneofhope.stoneofhope.data.subscription

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.account.AccountService
import com.stoneofhope.stoneofhope.ui.account.AccountPresentation
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** docs/SUBSCRIPTION_RETENTION_PLAN.md §6 paywall table, the `store` field, and the Account page's decisions. */
@RunWith(AndroidJUnit4::class)
class SubscriptionPurchaseRulesTest {
    private val now = Instant.parse("2026-11-19T00:00:00Z")
    private fun days(n: Long) = now.plusSeconds(n * 86_400)
    private fun active(endsInDays: Long?, store: String? = "google_play", willRenew: Boolean = true) =
        SubscriptionEntitlement.of(SubscriptionState(SubscriptionState.Status.Active, expiresAt = endsInDays?.let(::days), willRenew = willRenew, store = store))
    private val expired = SubscriptionEntitlement.of(SubscriptionState(SubscriptionState.Status.Expired))
    private fun can(e: SubscriptionEntitlement) = SubscriptionPurchaseRules.canPurchase(e, now)

    @Test fun thePaywallTable() {
        assertFalse("unknown offers nothing until it is read", can(SubscriptionEntitlement.Unknown))
        assertTrue("never subscribed", can(SubscriptionEntitlement.None))
        assertTrue("expired", can(expired))
        assertFalse("auto-renewing: never offered, however close the end", can(active(2)))
        assertFalse("auto-renewing, far from the end", can(active(31)))
        assertFalse("auto-renewing, past the end but not yet expired by the backend (grace)", can(active(-1)))
        assertFalse("active without an end date offers nothing", can(active(null, willRenew = false)))
        assertFalse("not renewing, far from the end", can(active(60, willRenew = false)))
        assertFalse("not renewing, 4 days left: not yet", can(active(4, willRenew = false)))
        assertTrue("not renewing, exactly 3 days left: the window opens", can(active(3, willRenew = false)))
        assertTrue(can(active(1, willRenew = false)))
        assertTrue("not renewing, past the end but not yet expired by the backend", can(active(-1, willRenew = false)))
    }

    @Test fun expiringSoonOnlyWhenNotRenewingAndWithin30Days() {
        fun soon(e: SubscriptionEntitlement) = SubscriptionPurchaseRules.isExpiringSoon(e, now)
        assertTrue(soon(active(30, willRenew = false)))
        assertTrue(soon(active(-1, willRenew = false)))
        assertFalse(soon(active(31, willRenew = false)))
        assertFalse(soon(active(null, willRenew = false)))
        assertFalse("auto-renewing", soon(active(2)))
        assertFalse(soon(SubscriptionEntitlement.None))
    }

    @Test fun anotherStoresSubscriptionIsNamed() {
        assertNull(SubscriptionPurchaseRules.otherStore(active(60)))
        assertNull("no store recorded", SubscriptionPurchaseRules.otherStore(active(60, store = null)))
        assertEquals(SubscriptionPurchaseRules.OtherStore.AppStore, SubscriptionPurchaseRules.otherStore(active(60, store = "app_store")))
        assertEquals(SubscriptionPurchaseRules.OtherStore.Unknown("stripe"), SubscriptionPurchaseRules.otherStore(active(60, store = "stripe")))
        assertNull("an expired App Store subscription is just expired", SubscriptionPurchaseRules.otherStore(SubscriptionEntitlement.of(SubscriptionState(SubscriptionState.Status.Expired, store = "app_store"))))
        assertNull(SubscriptionPurchaseRules.otherStore(SubscriptionEntitlement.None))
        assertNull(SubscriptionPurchaseRules.otherStore(SubscriptionEntitlement.Unknown))
    }

    @Test fun theStoreFieldIsReadAndCached() {
        val state = SubscriptionState.fromWire(mapOf("status" to "active", "store" to "google_play", "expiresAt" to days(30)))!!
        assertEquals("google_play", state.store)
        assertEquals(state.copy(expiresAt = Instant.ofEpochMilli(state.expiresAt!!.toEpochMilli())), SubscriptionState.fromJson(state.toJson()))
        assertNull(SubscriptionState.fromWire(mapOf("status" to "active"))!!.store)
        assertNull(SubscriptionState.fromJson(SubscriptionState(SubscriptionState.Status.Active).toJson())!!.store)
    }

    @Test fun billingPeriodsBecomeDays() {
        assertEquals(7, billingPeriodDays("P7D"))
        assertEquals(7, billingPeriodDays("P1W"))
        assertEquals(30, billingPeriodDays("P1M"))
        assertEquals(33, billingPeriodDays("P1M3D"))
        assertEquals(365, billingPeriodDays("P1Y"))
        assertNull(billingPeriodDays("P"))
        assertNull(billingPeriodDays("nonsense"))
    }

    // Account page

    @Test fun theSubscribedDetailLine() {
        assertEquals(AccountPresentation.Detail.Renews(days(40), priceShown = true), AccountPresentation.detail(active(40)))
        assertEquals("this store's price says nothing about an App Store subscription", AccountPresentation.Detail.Renews(days(40), priceShown = false), AccountPresentation.detail(active(40, store = "app_store")))
        assertEquals(AccountPresentation.Detail.Ends(days(40)), AccountPresentation.detail(active(40, willRenew = false)))
        assertEquals(AccountPresentation.Detail.None, AccountPresentation.detail(expired))
        assertEquals(AccountPresentation.Detail.None, AccountPresentation.detail(active(null)))
        assertFalse(AccountPresentation.billingIssue(active(5)))
        assertTrue(AccountPresentation.billingIssue(SubscriptionEntitlement.of(SubscriptionState(SubscriptionState.Status.Active, billingIssue = true))))
        assertFalse(AccountPresentation.billingIssue(SubscriptionEntitlement.of(SubscriptionState(SubscriptionState.Status.Expired, billingIssue = true))))
    }

    @Test fun theNamedSignInPrefersGoogleOrApple() {
        fun provider(vararg ids: String) = AccountPresentation.provider(AccountService.SignedInUser("u", null, providerIds = ids.toList()))
        assertEquals("google.com", provider("password", "google.com"))
        assertEquals("apple.com", provider("apple.com"))
        assertEquals("password", provider("password"))
        assertEquals("", provider())
    }
}
