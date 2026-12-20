package com.navhud

import com.navhud.engine.*
import org.junit.Assert.*
import org.junit.Test

class PhraseDictionaryTest {
    private fun cmd(s: String) = PhraseDictionary.parse(s)?.command

    @Test fun english() {
        assertEquals(Command.LEFT, cmd("Turn left onto Main St"))
        assertEquals(Command.RIGHT, cmd("In 200 m turn right"))
        assertEquals(Command.SLIGHT_LEFT, cmd("Slight left"))
        assertEquals(Command.SLIGHT_RIGHT, cmd("Keep right"))
        assertEquals(Command.SLIGHT_LEFT, cmd("Take the left exit"))
        assertEquals(Command.STRAIGHT, cmd("Continue straight"))
        assertEquals(Command.UTURN_LEFT, cmd("Make a U-turn"))
        assertEquals(Command.UTURN_RIGHT, cmd("Make a U-turn on the right"))
    }

    @Test fun similarInstructionsAreNotInterchangeable() {
        assertNotEquals(cmd("Turn left"), cmd("Slight left"))
        assertNotEquals(cmd("Turn left"), cmd("Make a U-turn"))
        assertNotEquals(cmd("At the roundabout take the 2nd exit"), cmd("Exit the roundabout"))
    }

    @Test fun roundabout() {
        val p = PhraseDictionary.parse("At the roundabout, take the 2nd exit")!!
        assertEquals(Command.ROUNDABOUT_ENTER, p.command)
        assertEquals(2, p.exitNumber)
        assertEquals(Command.ROUNDABOUT_EXIT, cmd("Exit the roundabout"))
        assertEquals(RoundDir.RIGHT, PhraseDictionary.parse("At the roundabout turn right")!!.roundDir)
        assertEquals(RoundDir.UNKNOWN, PhraseDictionary.parse("Enter the roundabout")!!.roundDir)
    }

    @Test fun persian() {
        val p = PhraseDictionary.parse("۲۰۰ متر دیگر به چپ بپیچید")!!
        assertEquals(Command.LEFT, p.command); assertEquals(200, p.distanceM)
        assertEquals(Command.RIGHT, cmd("به راست بپیچید"))
        assertEquals(Command.STRAIGHT, cmd("مستقیم ادامه دهید"))
        assertEquals(Command.ROUNDABOUT_EXIT, cmd("از میدان خارج شوید"))
        assertEquals(Command.ROUNDABOUT_ENTER, cmd("در میدان از خروجی دوم خارج شوید"))
        assertEquals(Command.UTURN_LEFT, cmd("دور بزنید"))
    }

    @Test fun arabic() {
        assertEquals(Command.LEFT, cmd("انعطف يسارا"))
        assertEquals(Command.RIGHT, cmd("انعطف يمينا"))
        assertEquals(Command.STRAIGHT, cmd("استمر مباشرة"))
    }

    @Test fun turkish() {
        val p = PhraseDictionary.parse("200 m sonra sola dönün")!!
        assertEquals(Command.LEFT, p.command); assertEquals(200, p.distanceM)
        assertEquals(Command.SLIGHT_RIGHT, cmd("Hafif sağa dönün"))
        assertEquals(Command.STRAIGHT, cmd("Düz devam edin"))
    }

    @Test fun russian() {
        assertEquals(Command.LEFT, cmd("Поверните налево"))
        val p = PhraseDictionary.parse("Через 300 м поверните направо")!!
        assertEquals(Command.RIGHT, p.command); assertEquals(300, p.distanceM)
        assertEquals(Command.UTURN_LEFT, cmd("Развернитесь"))
        val r = PhraseDictionary.parse("Круговое движение, второй съезд")!!
        assertEquals(Command.ROUNDABOUT_ENTER, r.command); assertEquals(2, r.exitNumber)
    }

    @Test fun azerbaijani() {
        assertEquals(Command.LEFT, cmd("Sola dönün"))
        assertEquals(Command.STRAIGHT, cmd("Düz gedin"))
    }

    @Test fun statuses() {
        assertEquals(NavStatus.ENDED, PhraseDictionary.parse("You have arrived")!!.status)
        assertEquals(NavStatus.GPS_LOST, PhraseDictionary.parse("GPS signal lost")!!.status)
        assertEquals(NavStatus.NO_INSTRUCTION, PhraseDictionary.parse("Rerouting")!!.status)
    }

    @Test fun distances() {
        assertEquals(1500, PhraseDictionary.extractDistance("1.5 km"))
        assertEquals(1500, PhraseDictionary.extractDistance("1,5 km"))
        assertNull(PhraseDictionary.extractDistance("5 min"))
    }

    @Test fun roadAndCompassMetadata() {
        val english = TextAnalyzer.analyze(listOf("Turn left", "onto Main Street", "Head north"))!!
        assertEquals("Main Street", english.roadName)
        assertEquals("north", english.heading)

        val persian = TextAnalyzer.analyze(listOf("به چپ بپیچید", "به خیابان آزادی", "به سمت شمال حرکت کنید"))!!
        assertEquals("خیابان آزادی", persian.roadName)
        assertEquals("شمال", persian.heading)
    }

    @Test fun latestStrongInstructionWinsOverOldSideLabel() {
        val parsed = TextAnalyzer.analyze(listOf("left", "Turn right"))!!
        assertEquals(Command.RIGHT, parsed.command)
    }

    @Test fun splitInstructionAndEnglishRoadAreRecovered() {
        val parsed = TextAnalyzer.analyze(listOf("Turn", "left", "onto Main Street"))!!
        assertEquals(Command.LEFT, parsed.command)
        assertEquals("Main Street", parsed.roadName)
    }

    @Test fun otherNavigationAppsKeepPersianStreetAndNearestArrow() {
        val parsed = TextAnalyzer.analyzeForOtherApps(listOf(
            "۲۰۰ متر دیگر به چپ بپیچید",
            "به خیابان آزادی",
            "۹۰۰ متر دیگر به راست بپیچید"
        ))!!
        assertEquals(Command.LEFT, parsed.command)
        assertEquals(200, parsed.distanceM)
        assertEquals("خیابان آزادی", parsed.roadName)
    }

    @Test fun nonGoogleAppsRejectInternalUiLabelsAsRoadNames() {
        assertNull(
            TextAnalyzer.extractRoadNameForOtherApps(
                listOf("نشان", "مسیریابی", "جستجو", "فعالیت پس زمینه", "ImageView")
            )
        )
        assertEquals(
            "خیابان آزادی",
            TextAnalyzer.extractRoadNameForOtherApps(listOf("خیابان آزادی"))
        )
    }

    @Test fun bannerRoadNameAndDirectionalGlyphs() {
        assertEquals(Command.LEFT, cmd("←"))
        assertEquals(Command.RIGHT, cmd("→"))
        assertEquals(
            "خیابان آزادی",
            TextAnalyzer.extractRoadNameFromBanner(listOf("در ۲۰۰ متر به چپ بپیچید", "خیابان آزادی"))
        )
        assertNull(TextAnalyzer.extractRoadNameFromBanner(listOf("در ۲۰۰ متر به چپ بپیچید", "راهنمای مسیر")))
    }

    @Test fun noInstruction() { assertNull(PhraseDictionary.parse("Good morning")) }
}
