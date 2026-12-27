package com.example.englishlearningsoftware;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SpeakingScoreTest {
    @Test
    public void evaluatesExactMatchIgnoringCaseAndPunctuation() {
        assertEquals(100, SpeakingActivity.evaluateSpokenWords(
                "I practice speaking English every day.",
                "i practice speaking english every day"));
    }

    @Test
    public void evaluatesPartialMatchAccurately() {
        assertEquals(67, SpeakingActivity.evaluateSpokenWords(
                "Could you speak a little more",
                "could you speak more"));
    }

    @Test
    public void returnsZeroForEmptySpeech() {
        assertEquals(0, SpeakingActivity.evaluateSpokenWords("Hello world", ""));
    }
}
