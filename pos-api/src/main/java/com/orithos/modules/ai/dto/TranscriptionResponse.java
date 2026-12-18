package com.orithos.modules.ai.dto;

/** Result of speech-to-text transcription. */
public record TranscriptionResponse(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Transcribed text.")
        String text,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Detected language code.", example = "en")
        String lang) {}
