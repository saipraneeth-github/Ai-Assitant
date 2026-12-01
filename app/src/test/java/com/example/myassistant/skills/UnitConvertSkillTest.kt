package com.example.myassistant.skills

import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitConvertSkillTest {
    @Test fun offline_conversion_phrases_cover_temperature_length_mass_and_volume() = runTest {
        val skill = UnitConvertSkill()
        val cases = listOf(
            "Convert 10 km to miles" to "10 kilometers is 6.21 miles.",
            "convert 0 celsius to fahrenheit" to "0 celsius is 32 fahrenheit.",
            "convert 100 celsius to fahrenheit" to "100 celsius is 212 fahrenheit.",
            "convert 32 fahrenheit to celsius" to "32 fahrenheit is 0 celsius.",
            "convert 1 meter to centimeters" to "1 meters is 100 centimeters.",
            "convert 1 kilometer to meters" to "1 kilometers is 1000 meters.",
            "convert 5 miles to kilometers" to "5 miles is 8.05 kilometers.",
            "convert 12 inches to feet" to "12 inches is 1 feet.",
            "convert 30 centimeters to inches" to "30 centimeters is 11.81 inches.",
            "convert 1 kilogram to grams" to "1 kilograms is 1000 grams.",
            "convert 250 grams to kilograms" to "250 grams is 0.25 kilograms.",
            "convert 1 pound to ounces" to "1 pounds is 16 ounces.",
            "convert 1 liter to milliliters" to "1 liters is 1000 milliliters.",
            "convert 1 gallon to cups" to "1 US gallons is 16 US cups.",
            "convert 2 cups to liters" to "2 US cups is 0.47 liters.",
            "convert 1 kelvin to celsius" to "1 kelvin is -272.15 celsius.",
        )
        for ((phrase, expected) in cases) {
            val match = skill.match(Utterance(phrase))
            assertTrue("no match for $phrase", match != null)
            val response = skill.run(stubContext, Utterance(phrase), match!!)
            assertEquals(phrase, expected, response.spoken)
        }
    }
}
