package com.moredr.reviewcheck.invite;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InviteCodeServiceTest {

    @Test
    void normalizesEmailToTrimmedLowercase() {
        assertEquals("me@gmail.com", InviteCodeService.normalizeEmail("  Me@Gmail.COM "));
    }

    @Test
    void rejectsBlankOrMalformedEmail() {
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail(null));
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail("   "));
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail("no-at-sign"));
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail("a@b"));
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail("a b@c.com"));
        assertThrows(InviteException.class, () -> InviteCodeService.normalizeEmail("a".repeat(250) + "@b.com"));
    }

    @Test
    void masksEmailForLogs() {
        assertEquals("ab***@gmail.com", InviteCodeService.mask("abcd@gmail.com"));
        assertEquals("a***@gmail.com", InviteCodeService.mask("a@gmail.com"));
    }

    @Test
    void codeIsAlwaysSixDigits() {
        InviteCodeService service = new InviteCodeService(null, null, 10, 60, 5, 50, 5);
        for (int i = 0; i < 1000; i++) {
            assertTrue(service.newCode().matches("\\d{6}"));
        }
    }
}
