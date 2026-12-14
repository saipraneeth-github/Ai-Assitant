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

    @Test fun routes_explicit_opentune_searches_without_stealing_unrelated_queries() {
        assertEquals(MediaCommand(MediaAction.SEARCH, "Example Song", "OpenTune", searchOnly = true),
            MediaParser.parse("Find the song Example Song in OpenTune"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Example Song", "Open Tune"),
            MediaParser.parse("Play Example Song on Open Tune"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Example Song", "OpenTune Prototype", searchOnly = true),
            MediaParser.parse("Find Example Song in OpenTune Prototype"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Example Song", "OpenTune Proto"),
            MediaParser.parse("Play Example Song in OpenTune Proto"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Example Song", "OpenTune Proto", searchOnly = true),
            MediaParser.parse("Find Example Song in OpenTune Proto"))
        assertNull(MediaParser.parse("Find the price of gold"))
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

    @Test fun finds_songs_without_needing_an_explicit_app_name() {
        val titled = MediaParser.parse("Could you search for the song Blue in Green by Miles Davis?")
        assertEquals(MediaAction.SEARCH, titled?.action)
        assertEquals("Blue in Green by Miles Davis", titled?.query)
        assertEquals("", titled?.appName)
        assertEquals(true, titled?.searchOnly)
        assertEquals(MediaCommand(MediaAction.SEARCH, "Blue in Green", "Spotify", searchOnly = true),
            MediaParser.parse("Find the track named Blue in Green on Spotify"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "", "OpenTune Prototype", searchOnly = true),
            MediaParser.parse("Search for a song in OpenTune Prototype"))
        assertEquals("", MediaParser.parse("Search for a song")?.query)
        assertNull(MediaParser.parse("Find the price of a song download"))
        assertNull(MediaParser.parse("Find my reminders"))
    }

    @Test fun explicit_no_playback_words_are_not_part_of_the_title() {
        assertEquals(
            MediaCommand(MediaAction.SEARCH, "Somewhere by Aretha Franklin", searchOnly = true, noPlayback = true),
            MediaParser.parse("Find Somewhere by Aretha Franklin, but do not play it"),
        )
        assertEquals(
            MediaCommand(MediaAction.SEARCH, "First Light", "OpenTune", searchOnly = true, noPlayback = true),
            MediaParser.parse("Look up the song First Light in OpenTune and don't play it yet"),
        )
        assertEquals(MediaCommand(MediaAction.SEARCH, "First Light", "OpenTune Prototype", searchOnly = true, noPlayback = true),
            MediaParser.parse("Find First Light in OpenTune Prototype without playing"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "First Light", "OpenTune", searchOnly = true, noPlayback = true),
            MediaParser.parse("Play First Light in OpenTune, but don't play it"))
        assertNull(MediaParser.parse("Find my notes but don't play anything"))
        assertNull(MediaParser.parse("Do not search for a song and do not play it"))
    }
}
