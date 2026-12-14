export interface WakeWordMatch {
  matched: boolean;
  trailingCommand: string;
}

const WAKE_WORD_REGEX =
  /(?:^|\s)(?:hey|he|hai|hi|ok|okay|हे|ऐ|हाय|ओके)\s*,?\s*(?:naina|nena|nainaa|नैना|नयना)\b[,.:!?।\s]*(.*)$/i;

const STANDALONE_HINDI_WAKE_REGEX = /^(?:हे\s*,?\s*नैना|ऐ\s*,?\s*नैना|नैना)[,.:!?।\s]*(.*)$/;

export const WakeWordDetector = {
  detect(rawText: string): WakeWordMatch {
    const trimmed = rawText.trim();
    if (!trimmed) {
      return { matched: false, trailingCommand: '' };
    }

    const match = trimmed.match(WAKE_WORD_REGEX);
    if (match) {
      return {
        matched: true,
        trailingCommand: (match[1] ?? '').trim(),
      };
    }

    const hindiMatch = trimmed.match(STANDALONE_HINDI_WAKE_REGEX);
    if (hindiMatch) {
      return {
        matched: true,
        trailingCommand: (hindiMatch[1] ?? '').trim(),
      };
    }

    return { matched: false, trailingCommand: '' };
  },
};
