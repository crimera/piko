package app.morphe.extension.newx.postfilter;

import static app.morphe.extension.newx.postfilter.CreatorFilter.Reason.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CreatorFilterTest {
    @Test public void distinguishesDisclosuresFromOffersAndSelfPromotion() {
        assertEquals(DISCLOSURE, CreatorFilter.detect("This post is sponsored by Acme."));
        assertEquals(DISCLOSURE, CreatorFilter.detect("На правах рекламы. Скидка по промокоду APP20."));
        assertEquals(AFFILIATE, CreatorFilter.detect("I earn a commission if you use this link."));
        assertEquals(OFFER, CreatorFilter.detect("По моему промокоду скидка 20% до пятницы."));
        assertEquals(SELF_PROMOTION, CreatorFilter.detect("I just released my new app."));
    }

    @Test public void avoidsAccusingReviewersAndQuotedAuthors() {
        assertEquals(KEEP, CreatorFilter.detect("The new headphones sound great."));
        assertEquals(KEEP, CreatorFilter.detect("«По моему промокоду скидка 20%» — типичная фраза."));
        assertEquals(KEEP, CreatorFilter.detect("What does #ad mean?"));
        assertEquals(KEEP, CreatorFilter.detect("Купил за свои деньги по промокоду APP20."));
    }
}
