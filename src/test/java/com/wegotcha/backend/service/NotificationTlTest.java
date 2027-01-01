package com.wegotcha.backend.service;

import org.junit.jupiter.api.Test;

import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.wegotcha.backend.service.NotificationTl.tl;
import static org.junit.jupiter.api.Assertions.*;

class NotificationTlTest {
    @Test
    void everyLineKeepsItsBlanks() {
        Stream.concat(NotificationTl.WHOLE.stream(), NotificationTl.TAILS.stream()).forEach(l ->
                assertEquals(slots(l.english()), slots(l.tagalog()), l.english()));
    }

    private static TreeSet<String> slots(String s) {
        return Pattern.compile("[{\\[]\\d[}\\]]").matcher(s).results().map(r -> r.group()).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    void namesAndTitlesAreCopied() {
        assertEquals("Nag-apply si Ana Cruz sa \"Fix the sink. Today\".", tl("Ana Cruz applied to \"Fix the sink. Today\"."));
        assertEquals("Inalok ka ni Ana ng \"Garden at home\" sa halagang ₱1,500. Buksan ang gig para tanggapin o tanggihan.",
                tl("Ana offered you \"Garden at home\" at ₱1,500. Open the gig to accept or decline."));
        assertEquals("Nag-apply si A{1} sa \"$1 \\ {0}\".", tl("A{1} applied to \"$1 \\ {0}\"."));
    }

    @Test
    void sentencesThatFollowAreTranslatedToo() {
        assertEquals("Tinanggap ni Ana ang booking mo para sa \"Garden\". Pagdating nila, buksan ang gig at ipakita ang arrival code mo.",
                tl("Ana accepted your booking for \"Garden\". When they arrive, open the gig and show your arrival code."));
        assertEquals("Isinara ng admin ang order #7 dahil hindi ito dumating. Ibalik ang ₱214 sa client. Dapat bayaran ka ng rider ng ₱164.",
                tl("Admin closed order #7 because it did not arrive. Return ₱214 to the client. The rider must pay you ₱164."));
        assertEquals("Kinansela ng property ang stay mo: Flooded. Dapat ibalik ng host ang ₱500 downpayment mo.",
                tl("The property cancelled your stay: Flooded. The host must return your ₱500 downpayment."));
    }

    @Test
    void aReasonInsideIsTranslatedToo() {
        assertEquals("25 GigCoins: Gigster fee para sa gig #9. Balance: 75.", tl("25 GigCoins: Gigster fee for gig #9. Balance: 75."));
        assertEquals("May customer na gustong umorder sa Ana's Bakery pero kulang ang GigCoins mo para sa system fee na kinukuha kapag natapos na. Mag-top up para tuloy ang mga order.",
                tl("A customer tried to order from Ana's Bakery but your GigCoins are not enough to pay the system fee charged on completion. Top up to keep receiving orders."));
    }

    @Test
    void aClosedDeliveryJobIsTranslated() {
        assertEquals("Sarado na ang delivery job", tl("Delivery job closed"));
    }

    @Test
    void unknownTextStaysEnglish() {
        assertEquals("Please bring your plate number.", tl("Please bring your plate number."));
        assertEquals("Something new. You don't need to pay.", tl("Something new. You don't need to pay."));
        assertEquals("", tl(""));
        assertNull(tl(null));
    }
}
