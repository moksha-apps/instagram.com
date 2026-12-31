package applet

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class PersonalWordsTest {
    @Test fun phrasesAreLiteralAndMatchAcrossCaseSpacingAndUnicodeForms() {
        val words = PersonalWords(setOf("café", "red fox", "a+b", "🐆", "example"))
        for (text in listOf("CAFE\u0301!", "red\n fox", "Red\u00a0FOX", "(a+b)", "first🐆last", "ｅｘａｍｐｌｅ", "ex\u200Bample"))
            assertTrue(text, words.comment(false, text))
        for (text in listOf("cafés", "red foxes", "aaaab", "counterexample", "example_id", "xexample example2"))
            assertFalse(text, words.comment(false, text))
        assertTrue(words.comment(false, "examples, example!"))
    }

    @Test fun limitsRejectEmptyDuplicateAndOverlongEntries() {
        val rules = PersonalWords(setOf("One two"))
        for (entry in listOf("  ", "\u200B", "ONE   TWO", "🐆".repeat(81))) assertNotNull(rules.problem(entry))
        assertNull(rules.problem("🐆".repeat(80)))
        assertNotNull(PersonalWords((1..100).map { it.toString() }.toSet()).problem("extra"))
    }

    @Test fun independentSwitchesCoverRepliesTranslationsAndCards() {
        val rules = PersonalWords(setOf("violet"))
        assertTrue(rules.comment(false, "hello", "Violet"))
        assertFalse(rules.comment(true, "violet"))
        assertTrue(rules.request(false, "hello", null, "violet"))
        assertFalse(rules.request(true, "violet"))
        assertFalse(rules.copy(comments = false).comment(false, "violet"))
        assertTrue(rules.copy(comments = false).request(false, "violet"))
        assertFalse(rules.copy(requests = false).request(false, "violet"))
        assertTrue(rules.copy(requests = false).comment(false, "violet"))
        assertFalse(rules.copy(entries = emptySet()).comment(false, "violet"))
    }

    @Test fun linkedChatsFilterUntilTheirMailboxIsKnown() {
        val rules = PersonalWords(setOf("lilac"))
        val text = "A lilac tree"
        for (folder in listOf(null, "", "other", "asks", "hidden")) {
            val current = mailbox(folder)
            assertNull(current.preview(rules, false, text))
            assertTrue(current.rules(rules)!!.request(false, text))
            assertEquals(text, current.preview(rules, true, text))
            assertEquals(text, current.preview(rules.copy(requests = false), false, text))
            assertNull(current.rules(PersonalWords()))
            assertEquals(text, current.preview(PersonalWords(), false, text))
        }
        assertEquals(Mailbox.UNKNOWN, mailbox(null))
        assertEquals(Mailbox.REQUEST, mailbox("asks"))
        assertEquals(Mailbox.REQUEST, mailbox("hidden"))
        assertEquals(Mailbox.REQUEST, mailbox("inbox", request = true))
        assertNull(mailbox("inbox").rules(rules))
        assertEquals(text, mailbox("inbox").preview(rules, false, text))
    }

    @Test fun searchesUseVisiblePreviewsAndKeepTheOriginalSender() {
        val rules = PersonalWords(setOf("red fox"))
        val names = listOf("Test sender", "example_handle")
        val text = "A Red Fox near the pond"
        val preview = rules.preview(false, text)
        assertNull(preview)
        assertFalse(matchesRequest("pond", names, preview))
        assertTrue(matchesRequest("sender", names, preview))
        assertTrue(matchesRequest("HANDLE", names, preview))
        assertTrue(matchesRequest("", names, preview))
        assertTrue(matchesRequest("Pond", names, rules.copy(requests = false).preview(false, text)))
        assertEquals(text, rules.preview(true, text))
        val search = SettingSearch("Reading filters", FILTER_TERMS)
        for (term in listOf("Hidden words", "READING", "MESSAGE REQUESTS", "hide like counts", "personal list", "plays", "emoji"))
            assertTrue(term, search.found(term))
        assertFalse(search.found("red fox"))
    }

    @Test fun switchingAccountsClearsMemoryAndRejectsOldCallbacks() {
        val prefs = preferences()
        val library = Library(prefs)
        val rules = PersonalWords(setOf("violet"), requests = false)
        library.bind("first")
        library.saveWords("first", rules)
        library.localCounts("first", true)
        library.bind("second")
        library.instagramCounts("second", true)
        library.saveWords("first", rules)
        library.localCounts("first", true)
        assertEquals(PersonalWords(), library.words)
        assertEquals(CountRules(instagram = true), library.counts)
        library.bind(null)
        library.saveWords("second", rules)
        assertEquals(PersonalWords(), library.words)
        assertEquals(CountRules(), library.counts)
        val restarted = Library(prefs)
        restarted.bind("first")
        assertEquals(rules, restarted.words)
        assertEquals(CountRules(local = true), restarted.counts)
        restarted.bind("second")
        assertEquals(PersonalWords(), restarted.words)
        assertEquals(CountRules(instagram = true), restarted.counts)
        assertNotEquals(mediaFile("profile1"), mediaFile("profile2"))
    }

    @Test fun quietTimesStayWithTheOwnerAndRejectInvalidSelections() {
        val prefs = preferences()
        val settings = Alerts(prefs)
        val initial = AlertRules(setOf(Alert.MESSAGES), quiet = true, start = 525, end = 900)
        settings.bind("one")
        settings.save("one", initial)
        settings.save("one", initial.copy(start = initial.end))
        assertEquals(initial, settings.rules)
        settings.bind("two")
        settings.save("one", initial)
        assertEquals(AlertRules(), settings.rules)
        settings.bind(null)
        settings.save("one", initial)
        assertEquals(AlertRules(), settings.rules)
        val restart = Alerts(prefs)
        restart.bind("one")
        assertEquals(initial, restart.rules)
    }

    @Test fun onlyTheCurrentOwnerCanUpdateSavedAudioShortcuts() {
        val prefs = preferences()
        val library = Library(prefs)
        val sound = SavedSound.from("123", "First: track", "Artist")!!
        library.bind("one")
        library.keepSound("one", sound, true)
        library.keepSound("one", sound, true)
        library.bind("two")
        library.keepSound("one", sound, true)
        assertTrue(library.sounds.isEmpty())
        library.bind(null)
        library.keepSound("one", sound, false)
        assertTrue(library.sounds.isEmpty())
        val restart = Library(prefs)
        restart.bind("one")
        assertEquals(listOf(sound), restart.sounds)
        restart.keepSound("one", sound, false)
        restart.bind("one")
        assertTrue(restart.sounds.isEmpty())
    }

    @Test fun savedSoundListIsBoundedAndNewestFirst() {
        val library = Library(preferences())
        library.bind("one")
        for (n in 1..105) library.keepSound("one", SavedSound.from("$n", "Sound $n", "")!!, true)
        library.bind("one")
        assertEquals((105 downTo 6).map { it.toString() }, library.sounds.map { it.id })
    }

    @Test fun sourcePanelPreferenceSurvivesRestartButDoesNotFollowAnotherAccount() {
        val prefs = preferences()
        val library = Library(prefs)
        library.bind("first")
        library.showSource("first", false)
        library.bind("second")
        library.showSource("first", false)
        assertTrue(library.showSource)
        library.bind(null)
        assertTrue(library.showSource)
        val restart = Library(prefs)
        restart.bind("first")
        assertFalse(restart.showSource)
        restart.bind("second")
        assertTrue(restart.showSource)
    }

    private fun preferences(): SharedPreferences {
        val data = mutableMapOf<String, Any>()
        val loader = javaClass.classLoader
        val editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "putBoolean", "putStringSet", "putInt", "putLong" -> { data[args[0] as String] = args[1]; proxy }
                "apply" -> null
                else -> error(method.name)
            }
        }
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getBoolean", "getLong", "getStringSet", "getInt" -> data[args[0] as String] ?: args[1]
                "edit" -> editor
                else -> error(method.name)
            }
        } as SharedPreferences
    }
}
