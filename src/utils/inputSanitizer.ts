const MAX_COMMAND_LENGTH = 500;
const MAX_QUERY_LENGTH = 250;
const MAX_URL_LENGTH = 2048;

const ZERO_WIDTH_REGEX = /[\u200B-\u200D\uFEFF]/g;
// eslint-disable-next-line no-control-regex
const CONTROL_CHARS_REGEX = /[\u0000-\u001F\u007F]/g;
const MULTI_SPACE_REGEX = /\s+/g;
const HOST_REGEX = /^[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/;

export const InputSanitizer = {
  sanitizeCommandText(raw: string): string {
    return raw
      .replace(CONTROL_CHARS_REGEX, ' ')
      .replace(MULTI_SPACE_REGEX, ' ')
      .trim()
      .slice(0, MAX_COMMAND_LENGTH);
  },

  sanitizeQueryParam(raw: string): string {
    return raw
      .replace(CONTROL_CHARS_REGEX, ' ')
      .replace(MULTI_SPACE_REGEX, ' ')
      .trim()
      .slice(0, MAX_QUERY_LENGTH);
  },

  normalizeBackendUrlInput(rawUrl: string): string {
    const cleaned = rawUrl
      .replace(ZERO_WIDTH_REGEX, '')
      .replace(CONTROL_CHARS_REGEX, '')
      .replace(/\s+/g, '');
    if (!cleaned) return '';
    const lower = cleaned.toLowerCase();
    if (lower.startsWith('https://') || lower.startsWith('http://')) {
      return cleaned;
    }
    if (!cleaned.includes('://') && !cleaned.includes(':')) {
      return `https://${cleaned}`;
    }
    return cleaned;
  },

  validateHttpsUrl(rawUrl: string): string | null {
    const cleaned = rawUrl.replace(ZERO_WIDTH_REGEX, '').replace(CONTROL_CHARS_REGEX, '').trim();
    if (!cleaned || cleaned.length > MAX_URL_LENGTH || /\s/.test(cleaned)) {
      return null;
    }
    try {
      const parsed = new URL(cleaned);
      if (parsed.protocol.toLowerCase() !== 'https:') return null;
      if (parsed.username || parsed.password) return null;
      if (!parsed.hostname || !HOST_REGEX.test(parsed.hostname)) return null;
      return parsed.toString();
    } catch {
      return null;
    }
  },

  validateExternalWebUrl(rawUrl: string): string | null {
    const cleaned = rawUrl.replace(ZERO_WIDTH_REGEX, '').replace(CONTROL_CHARS_REGEX, '').trim();
    if (!cleaned || cleaned.length > MAX_URL_LENGTH || /\s/.test(cleaned)) {
      return null;
    }
    let withScheme: string;
    const lower = cleaned.toLowerCase();
    if (lower.startsWith('https://')) {
      withScheme = cleaned;
    } else if (lower.startsWith('http://')) {
      withScheme = `https://${cleaned.slice('http://'.length)}`;
    } else if (cleaned.includes('://') || cleaned.includes(':')) {
      return null;
    } else {
      withScheme = `https://${cleaned}`;
    }
    return this.validateHttpsUrl(withScheme);
  },
};
