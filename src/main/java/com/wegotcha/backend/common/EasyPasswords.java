package com.wegotcha.backend.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;

/** Refuses new passwords that are easy to guess. The website and the app follow the same rule. */
public final class EasyPasswords {
    private static final String[] RUNS = {"01234567890", "abcdefghijklmnopqrstuvwxyz", "qwertyuiopasdfghjklzxcvbnm"};
    private static final Set<String> COMMON = Set.of(("password passwd pssword pssw0rd passw0rd qwerty qwertyuiop asdf asdfgh asdfghjkl "
        + "zxcvbn zxcvbnm qazwsx q2w3e4r a1b2c3d abc abcd abcde abcdef iloveyou iloveu loveyou admin administrator welcome letmein "
        + "login user guest test testing hello monkey dragon football basketball sunshine princess superman batman secret master "
        + "freedom whatever computer internet samsung facebook google gcash wegotcha gigcoin gigcoins philippines pilipinas pinoy "
        + "pinay mahalkita mahalko mabuhay maganda gwapo pogi jollibee bamban tarlac manila barangay kanto raket").split(" "));

    private EasyPasswords() {}

    public static void require(String password, String... personal) {
        if (tooEasy(password, personal)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This password is too easy to guess. Try a few words together.");
        }
    }

    public static boolean tooEasy(String password, String... personal) {
        String p = password.toLowerCase(Locale.ROOT);
        String plain = plain(p);
        // Again without the symbols, so 12345678! is caught; under 6 left is too little to judge.
        if (patterned(p) || plain.length() >= 6 && patterned(plain)) return true;
        String core = core(p);
        if (COMMON.contains(core)) return true;
        for (String value : personal) {
            if (value == null) continue;
            String own = value.toLowerCase(Locale.ROOT);
            int at = own.indexOf('@');
            if (at >= 0) own = own.substring(0, at);
            String ownCore = core(own);
            if (ownCore.length() >= 3 && ownCore.equals(core)) return true;
            String ownPlain = plain(own); // for an email that is only numbers
            if (ownPlain.length() >= 3 && ownPlain.equals(plain)) return true;
        }
        return false;
    }

    /** A short piece repeated, or a straight run along the digits, alphabet or keyboard. */
    private static boolean patterned(String s) {
        if (IntStream.rangeClosed(1, 4).anyMatch(size -> repeats(s, size))) return true;
        String reversed = new StringBuilder(s).reverse().toString();
        return Arrays.stream(RUNS).anyMatch(run -> run.contains(s) || run.contains(reversed));
    }

    private static boolean repeats(String s, int size) {
        return IntStream.range(0, s.length()).allMatch(i -> s.charAt(i) == s.charAt(i % size));
    }

    private static String plain(String s) {
        return s.codePoints().filter(Character::isLetterOrDigit)
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    private static String core(String s) {
        return plain(s).replaceAll("^\\p{Nd}+|\\p{Nd}+$", "");
    }
}
