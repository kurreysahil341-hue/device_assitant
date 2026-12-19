const MAX_COMMAND_LENGTH = 500;
const MAX_QUERY_LENGTH = 250;
const MAX_URL_LENGTH = 2048;
const MAX_TOKEN_LENGTH = 4096;

const ZERO_WIDTH_REGEX = /[\u200B-\u200D\uFEFF]/g;
// eslint-disable-next-line no-control-regex
const CONTROL_CHARS_REGEX = /[\u0000-\u001F\u007F]/g;
const MULTI_SPACE_REGEX = /\s+/g;
const HOST_REGEX = /^[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/;
const IPV4_REGEX = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/;
const SAFE_TEL_REGEX = /^\+?[0-9*#]{3,20}$/;

function isDisallowedHostname(hostname: string): boolean {
  const lower = hostname.toLowerCase().replace(/\.$/, '');
  if (!lower) return true;
  if (
    lower === 'localhost' ||
    lower.endsWith('.localhost') ||
    lower.endsWith('.local') ||
    lower.endsWith('.internal') ||
    lower.endsWith('.home.arpa') ||
    lower.includes(':')
  ) {
    return true;
  }
  // Reject raw IPv4 literals (blocks loopback, private LAN, link-local, and cloud metadata endpoints)
  if (IPV4_REGEX.test(lower)) {
    return true;
  }
  return false;
}

export const InputSanitizer = {
  sanitizeCommandText(raw: string): string {
    return raw
      .replace(ZERO_WIDTH_REGEX, '')
      .replace(CONTROL_CHARS_REGEX, ' ')
      .replace(MULTI_SPACE_REGEX, ' ')
      .trim()
      .slice(0, MAX_COMMAND_LENGTH);
  },

  sanitizeQueryParam(raw: string): string {
    return raw
      .replace(ZERO_WIDTH_REGEX, '')
      .replace(CONTROL_CHARS_REGEX, ' ')
      .replace(MULTI_SPACE_REGEX, ' ')
      .trim()
      .slice(0, MAX_QUERY_LENGTH);
  },

  sanitizeBearerToken(raw: string): string | null {
    const cleaned = raw.replace(ZERO_WIDTH_REGEX, '').trim();
    if (
      !cleaned ||
      cleaned.length > MAX_TOKEN_LENGTH ||
      CONTROL_CHARS_REGEX.test(cleaned) ||
      /\s/.test(cleaned)
    ) {
      return null;
    }
    return cleaned;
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
      if (isDisallowedHostname(parsed.hostname)) return null;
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

  sanitizeActionHref(rawUrl: string | undefined): string | null {
    if (!rawUrl) return null;
    const cleaned = rawUrl.replace(ZERO_WIDTH_REGEX, '').replace(CONTROL_CHARS_REGEX, '').trim();
    if (!cleaned || cleaned.length > MAX_URL_LENGTH) return null;
    if (cleaned.toLowerCase().startsWith('tel:')) {
      const rawNumber = cleaned.slice(4);
      let decoded = rawNumber;
      try {
        decoded = decodeURIComponent(rawNumber);
      } catch {
        return null;
      }
      const compact = decoded.replace(/[\s()-]/g, '');
      if (!SAFE_TEL_REGEX.test(compact)) return null;
      return `tel:${encodeURIComponent(compact)}`;
    }
    return this.validateHttpsUrl(cleaned);
  },
};
