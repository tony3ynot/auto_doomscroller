package com.autodoomscroller.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeParsingTest {

    @Test
    fun channel() = assertEquals("duktem", channelFromDescription("@duktem 채널로 이동"))

    @Test
    fun koreanChannelHandle() = assertEquals("먹기전에-l8b", channelFromDescription("@먹기전에-l8b 채널로 이동"))

    @Test
    fun otherDescriptionIsNotAChannel() = assertNull(channelFromDescription("@duktem을(를) 구독합니다."))

    @Test
    fun englishChannel() {
        assertEquals("duktem", channelFromDescription("Go to channel @duktem"))
        assertNull(channelFromDescription("Subscribe to @duktem."))
    }

    @Test
    fun aHandleOnItsOwn() {
        assertEquals("먹기전에-l8b", handle("@먹기전에-l8b"))
        assertNull(handle("Subscribe to @duktem."))
        assertNull(handle("@duktem 채널로 이동"))
        assertNull(handle("duktem"))
    }

    @Test
    fun englishTimeBar() {
        assertEquals(2_000L to 56_000L, parseTimeBar("0 minutes 2 seconds of 0 minutes 56 seconds"))
        assertEquals(65_000L to 3_723_000L, parseTimeBar("1 minute 5 seconds of 1 hour 2 minutes 3 seconds"))
    }

    @Test
    fun englishCounts() {
        assertEquals(1_500L, CountParser.parse("like this video along with 1.5 thousand other people"))
        assertEquals(770L, CountParser.parse("like this video along with 770 other people"))
        assertEquals(2_300_000L, CountParser.parse("like this video along with 2.3 million other people"))
        assertEquals(892L, CountParser.parse("View 892 comments"))
        assertTrue(isCommentsButton("View 892 comments"))
        assertTrue(isCommentsButton("댓글 534개 보기"))
        assertFalse(isCommentsButton("Share this video"))
    }

    @Test
    fun timeBar() = assertEquals(8_000L to 58_000L, parseTimeBar("0분 58초 중 0분 8초"))

    @Test
    fun timeBarWithHours() = assertEquals(65_000L to 3_723_000L, parseTimeBar("1시간 2분 3초 중 1분 5초"))

    @Test
    fun unrelatedTextIsNotATimeBar() = assertNull(parseTimeBar("동영상 진행률"))

    @Test
    fun adSlotLabels() {
        assertTrue(isAdLabel("광고"))
        assertTrue(isAdLabel("스폰서"))
        assertTrue(isAdLabel("아쿠아랜드: 크레이지 서바이벌\n광고\n별점 4.6\n무료"))
    }

    @Test
    fun sponsoredContentIsNotAnAdSlot() {
        assertFalse(isAdLabel("유료 광고 포함"))
        assertFalse(isAdLabel("수수료 지급"))
        assertFalse(isAdLabel("광고 없이 보는 법"))
        assertTrue(isPaidPromotionLabel("수수료 지급"))
        assertTrue(isPaidPromotionLabel("유료 광고 포함"))
    }

    @Test
    fun counts() {
        assertEquals(31_000L, CountParser.parse("다른 사용자 3.1만명과 함께 이 동영상에 좋아요 표시"))
        assertEquals(770L, CountParser.parse("다른 사용자 770명과 함께 이 동영상에 좋아요 표시"))
        assertEquals(534L, CountParser.parse("댓글 534개 보기"))
        assertNull(CountParser.parse("댓글을 사용할 수 없습니다."))
    }
}
