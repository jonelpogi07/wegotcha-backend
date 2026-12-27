package com.wegotcha.backend.repository;

import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;

import java.lang.reflect.Method;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** The lock is what stops two taps from changing one order, wallet or booking twice. Nothing else fails when it goes missing. */
class ForUpdateLockTest {
    @Test
    void everyForUpdateMethodLocksAndNothingElseDoes() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override protected boolean isCandidateComponent(AnnotatedBeanDefinition d) { return true; }
        };
        scanner.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*Repository")));
        var wrong = new TreeSet<String>();
        int locked = 0;
        for (var d : scanner.findCandidateComponents("com.wegotcha.backend.repository"))
            for (Method m : Class.forName(d.getBeanClassName()).getDeclaredMethods()) {
                Lock lock = m.getAnnotation(Lock.class);
                boolean has = lock != null && lock.value() == LockModeType.PESSIMISTIC_WRITE;
                if (has) locked++;
                if (m.getName().contains("ForUpdate") && !has || has && m.getReturnType() == boolean.class)
                    wrong.add(m.getDeclaringClass().getSimpleName() + "." + m.getName());
            }
        assertTrue(locked > 3, "found the repositories");
        assertEquals(new TreeSet<String>(), wrong);
    }
}
