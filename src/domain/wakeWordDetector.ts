export interface WakeWordMatch {
  matched: boolean;
  trailingCommand: string;
}

const WAKE_WORD_REGEX =
  /(?:^|\s)(?:hey|he|hai|hay|hi|hii|a|ok|okay|हे|ऐ|है|ए|हाय|ओके)\s*,?\s*(?:naina|nena|nainaa|nina|neena|nyna|nana|नैना|नयना|नेना|नीना)(?=$|[\s,.:!?।])[,.:!?।\s]*(.*)$/i;

const STANDALONE_WAKE_REGEX =
  /^(?:हे\s*,?\s*(?:नैना|नेना|नीना)|ऐ\s*,?\s*(?:नैना|नेना|नीना)|है\s*,?\s*नैना|naina|nena|nainaa|नैना|नयना|नेना|नीना)(?=$|[\s,.:!?।])[,.:!?।\s]*(.*)$/i;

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

    const standaloneMatch = trimmed.match(STANDALONE_WAKE_REGEX);
    if (standaloneMatch) {
      return {
        matched: true,
        trailingCommand: (standaloneMatch[1] ?? '').trim(),
      };
    }

    return { matched: false, trailingCommand: '' };
  },
};
