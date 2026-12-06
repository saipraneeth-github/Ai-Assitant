package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaParserTest {
    @Test fun open_a_named_app_and_pass_the_song_title() {
        assertEquals(
            MediaCommand(MediaAction.SEARCH, "Pedhavi Chivaraney", "Tune"),
            MediaParser.parse("Open Tune and then play song Pedhavi Chivaraney."),
        )
    }

    @Test fun skips_and_goes_back() {
        assertEquals(MediaCommand(MediaAction.NEXT), MediaParser.parse("Change the song!"))
        assertEquals(MediaCommand(MediaAction.NEXT), MediaParser.parse("skip this track"))
        assertEquals(MediaCommand(MediaAction.NEXT), MediaParser.parse("play next"))
        assertEquals(MediaCommand(MediaAction.NEXT), MediaParser.parse("play next song"))
        assertEquals(MediaCommand(MediaAction.NEXT), MediaParser.parse("play the next track"))
        assertEquals(MediaCommand(MediaAction.PREVIOUS), MediaParser.parse("previous song"))
        assertEquals(MediaCommand(MediaAction.PREVIOUS), MediaParser.parse("play previous"))
        assertEquals(MediaCommand(MediaAction.PREVIOUS), MediaParser.parse("play previous song"))
        assertEquals(MediaCommand(MediaAction.PREVIOUS), MediaParser.parse("play the previous track"))
    }

    @Test fun pauses_stops_and_resumes() {
        assertEquals(MediaCommand(MediaAction.PAUSE), MediaParser.parse("pause the music"))
        assertEquals(MediaCommand(MediaAction.STOP), MediaParser.parse("stop music"))
        assertEquals(MediaCommand(MediaAction.STOP), MediaParser.parse("stop the music"))
        assertEquals(MediaCommand(MediaAction.STOP), MediaParser.parse("stop playing"))
        assertNull(MediaParser.parse("stop"))
        assertEquals(MediaCommand(MediaAction.PLAY), MediaParser.parse("play music"))
        assertEquals(MediaCommand(MediaAction.PLAY, appName = "Spotify"), MediaParser.parse("Could you play some music on Spotify?"))
    }

    @Test fun searches_in_named_app() {
        assertEquals(MediaCommand(MediaAction.SEARCH, "Take On Me", "Spotify"), MediaParser.parse("Play Take On Me on Spotify"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Adele", "My Player"), MediaParser.parse("Play Adele in app My Player"))
    }

    @Test fun keeps_words_and_punctuation_in_song_titles() {
        assertEquals(MediaCommand(MediaAction.SEARCH, "Lean on Me"), MediaParser.parse("Play Lean on Me"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Hello, Goodbye"), MediaParser.parse("Play Hello, Goodbye"))
    }

    @Test fun distinguishes_missing_song_from_unrelated_command() {
        assertEquals(MediaCommand(MediaAction.SEARCH), MediaParser.parse("play"))
        assertNull(MediaParser.parse("open Spotify"))
        assertNull(MediaParser.parse("who sings this song"))
        assertNull(MediaParser.parse("remind me to play a song"))
    }
}
