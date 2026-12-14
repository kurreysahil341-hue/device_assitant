const ALLOWED_CHARS_REGEX = /[^0-9+]/g;
const E164_OR_LOCAL_REGEX = /^\+?[0-9]{7,15}$/;

export const PhoneNumberValidator = {
  normalize(raw: string): string {
    const trimmed = raw.trim();
    if (!trimmed) return '';
    const hasLeadingPlus = trimmed.startsWith('+');
    const digitsOnly = trimmed.replace(/[^0-9]/g, '');
    if (!digitsOnly) return '';
    return hasLeadingPlus ? `+${digitsOnly}` : digitsOnly;
  },

  isValid(raw: string): boolean {
    const normalized = this.normalize(raw);
    return E164_OR_LOCAL_REGEX.test(normalized);
  },

  extractPhoneNumber(utterance: string): string | null {
    const cleaned = utterance.replace(ALLOWED_CHARS_REGEX, ' ');
    const tokens = cleaned
      .trim()
      .split(/\s+/)
      .filter((t) => t.length > 0);
    for (const token of tokens) {
      if (this.isValid(token)) {
        return this.normalize(token);
      }
    }
    const combined = this.normalize(utterance);
    const digitLen = combined.replace('+', '').length;
    if (this.isValid(combined) && digitLen >= 7 && digitLen <= 15) {
      return combined;
    }
    return null;
  },
};
