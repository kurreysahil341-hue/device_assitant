import {
  AssistantLanguage,
  AssistantSettings,
  CommandExecutionResult,
  CommandIntent,
  ContactMatch,
  NetworkState,
  PermissionName,
  PermissionStatusSnapshot,
  SecurityAssessment,
  SystemAppTarget,
  VoiceHistoryItem,
  LANGUAGE_META,
} from '../domain/models';
import { networkStatusMessage, pick } from '../utils/bilingualTextProvider';
import { levenshteinDistance } from '../domain/commandProcessor';
import { InputSanitizer } from '../utils/inputSanitizer';
import { PhoneNumberValidator } from '../utils/phoneNumberValidator';

const SETTINGS_KEY = 'aether_voice_settings_v1';
const HISTORY_KEY = 'aether_voice_history_v1';
const SECRETS_KEY = 'aether_voice_secure_secrets_v1';
const PERMISSIONS_KEY = 'aether_voice_permissions_v1';
const CONTACTS_KEY = 'aether_voice_contacts_v1';

const DEFAULT_AI_BACKEND_URL = (import.meta.env.VITE_DEFAULT_AI_BACKEND_URL ?? '').trim();

const DEFAULT_CONTACTS: ContactMatch[] = [
  {
    id: 'c1',
    displayName: 'Rahul Sharma',
    phoneNumbers: [{ number: '+91 98765 43210', label: 'Mobile' }],
  },
  {
    id: 'c2',
    displayName: 'Rahul Verma',
    phoneNumbers: [
      { number: '+91 98111 22334', label: 'Mobile' },
      { number: '+91 11 2654 8890', label: 'Work' },
    ],
  },
  {
    id: 'c3',
    displayName: 'Priya Patel',
    phoneNumbers: [
      { number: '+91 98220 11223', label: 'Mobile' },
      { number: '+91 22 4012 9988', label: 'Office' },
    ],
  },
  {
    id: 'c4',
    displayName: 'Mom',
    phoneNumbers: [{ number: '+91 98450 67890', label: 'Home' }],
  },
  {
    id: 'c5',
    displayName: 'Ananya Singh',
    phoneNumbers: [{ number: '+91 97654 32109', label: 'Mobile' }],
  },
];

function safeReadJson<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function safeWriteJson(key: string, value: unknown): boolean {
  try {
    window.localStorage.setItem(key, JSON.stringify(value));
    return true;
  } catch {
    return false;
  }
}

export const DeviceSecurityChecker = {
  assess(): SecurityAssessment {
    const isSecureContext =
      typeof window !== 'undefined' &&
      (window.isSecureContext || window.location.protocol === 'https:' || window.location.hostname === 'localhost');

    let storageOk = false;
    try {
      const testKey = '__aether_storage_test__';
      window.localStorage.setItem(testKey, '1');
      window.localStorage.removeItem(testKey);
      storageOk = isSecureContext;
    } catch {
      storageOk = false;
    }

    return {
      isDeviceRooted: false,
      isDebuggerAttached: false,
      isDebuggableFlagSet: import.meta.env.DEV,
      isTamperSuspected: false,
      isSecureStorageAvailable: storageOk,
      hasWarnings: !storageOk,
    };
  },
};

const MAX_RESPONSE_BYTES = 65_536;

// Keep optional Bearer tokens in JS memory only (never persisted in browser storage).
let sessionAuthToken = '';

interface StoredConfig {
  aiBackendUrl: string;
  authToken?: string;
}

export const SecureStorageRepository = {
  getSecrets(): { aiBackendUrl: string; authToken: string } {
    const stored = safeReadJson<StoredConfig>(SECRETS_KEY, {
      aiBackendUrl: DEFAULT_AI_BACKEND_URL,
    });
    const validatedUrl = stored.aiBackendUrl
      ? InputSanitizer.validateHttpsUrl(stored.aiBackendUrl) ?? ''
      : DEFAULT_AI_BACKEND_URL;

    // Actively scrub any legacy Bearer token that may have been persisted earlier
    if (typeof stored.authToken === 'string' && stored.authToken.length > 0) {
      safeWriteJson(SECRETS_KEY, { aiBackendUrl: validatedUrl });
    }

    return {
      aiBackendUrl: validatedUrl,
      authToken: sessionAuthToken,
    };
  },

  getAiBackendUrl(): string {
    return this.getSecrets().aiBackendUrl || DEFAULT_AI_BACKEND_URL;
  },

  getAiAuthToken(): string {
    return sessionAuthToken;
  },

  setAiBackendUrl(url: string): boolean {
    const normalized = InputSanitizer.normalizeBackendUrlInput(url);
    if (!normalized) {
      return safeWriteJson(SECRETS_KEY, { aiBackendUrl: '' });
    }
    const validated = InputSanitizer.validateHttpsUrl(normalized);
    if (!validated) return false;
    return safeWriteJson(SECRETS_KEY, { aiBackendUrl: validated });
  },

  setAiAuthToken(token: string): boolean {
    const clean = InputSanitizer.sanitizeBearerToken(token);
    if (!clean) return false;
    sessionAuthToken = clean;
    return true;
  },

  clearSecrets(): boolean {
    sessionAuthToken = '';
    return safeWriteJson(SECRETS_KEY, { aiBackendUrl: '' });
  },
};

export const SettingsRepository = {
  load(): AssistantSettings {
    const secrets = SecureStorageRepository.getSecrets();
    const saved = safeReadJson<Partial<AssistantSettings>>(SETTINGS_KEY, {});
    return {
      preferredLanguage: saved.preferredLanguage === 'HINDI' ? 'HINDI' : 'ENGLISH',
      aiBackendUrl: secrets.aiBackendUrl,
      hasAuthToken: secrets.authToken.length > 0,
      autoSpeakResponses: saved.autoSpeakResponses ?? true,
      preferDirectCall: saved.preferDirectCall ?? true,
      wakeWordEnabled: saved.wakeWordEnabled ?? true,
      darkModeOverride: saved.darkModeOverride === undefined ? null : saved.darkModeOverride,
    };
  },

  save(settings: AssistantSettings): void {
    safeWriteJson(SETTINGS_KEY, {
      preferredLanguage: settings.preferredLanguage,
      autoSpeakResponses: settings.autoSpeakResponses,
      preferDirectCall: settings.preferDirectCall,
      wakeWordEnabled: settings.wakeWordEnabled,
      darkModeOverride: settings.darkModeOverride,
    });
  },
};

export const HistoryRepository = {
  load(): VoiceHistoryItem[] {
    const raw = safeReadJson<VoiceHistoryItem[]>(HISTORY_KEY, []);
    if (!Array.isArray(raw)) return [];
    return raw.slice(0, 50).map((item) => ({
      ...item,
      query: InputSanitizer.sanitizeCommandText(String(item?.query ?? '')),
      response: InputSanitizer.sanitizeCommandText(String(item?.response ?? '')),
      actionUrl: InputSanitizer.sanitizeActionHref(item?.actionUrl) ?? undefined,
      actionLabel: item?.actionLabel
        ? InputSanitizer.sanitizeQueryParam(String(item.actionLabel))
        : undefined,
    }));
  },

  save(items: VoiceHistoryItem[]): void {
    const sanitized = items.slice(0, 50).map((item) => ({
      ...item,
      query: InputSanitizer.sanitizeCommandText(item.query),
      response: InputSanitizer.sanitizeCommandText(item.response),
      actionUrl: InputSanitizer.sanitizeActionHref(item.actionUrl) ?? undefined,
    }));
    safeWriteJson(HISTORY_KEY, sanitized);
  },

  clear(): void {
    safeWriteJson(HISTORY_KEY, []);
  },
};

export const PermissionRepository = {
  load(): PermissionStatusSnapshot {
    const defaults: PermissionStatusSnapshot = {
      recordAudioGranted: false,
      readContactsGranted: true,
      callPhoneGranted: false,
      readPhoneStateGranted: true,
      answerPhoneCallsGranted: true,
    };
    return {
      ...defaults,
      ...safeReadJson<Partial<PermissionStatusSnapshot>>(PERMISSIONS_KEY, {}),
    };
  },

  save(snapshot: PermissionStatusSnapshot): void {
    safeWriteJson(PERMISSIONS_KEY, snapshot);
  },

  isGranted(snapshot: PermissionStatusSnapshot, permission: PermissionName): boolean {
    switch (permission) {
      case 'RECORD_AUDIO':
        return snapshot.recordAudioGranted;
      case 'READ_CONTACTS':
        return snapshot.readContactsGranted;
      case 'CALL_PHONE':
        return snapshot.callPhoneGranted;
      case 'READ_PHONE_STATE':
        return snapshot.readPhoneStateGranted;
      case 'ANSWER_PHONE_CALLS':
        return snapshot.answerPhoneCallsGranted;
    }
  },
};

export function readBrowserNetworkState(simulatedOffline: boolean): NetworkState {
  if (simulatedOffline) {
    return {
      isConnected: false,
      hasInternet: false,
      isWifi: false,
      isMobileData: false,
      simulatedOffline: true,
    };
  }
  const online = typeof navigator !== 'undefined' ? navigator.onLine : true;
  const conn = (navigator as Navigator & {
    connection?: { type?: string; effectiveType?: string };
  }).connection;

  const isMobileData = conn?.type === 'cellular';
  const isWifi = online && !isMobileData;

  return {
    isConnected: online,
    hasInternet: online,
    isWifi,
    isMobileData,
    simulatedOffline: false,
  };
}

export const ContactRepository = {
  getAll(): ContactMatch[] {
    const saved = safeReadJson<ContactMatch[] | null>(CONTACTS_KEY, null);
    if (saved && Array.isArray(saved)) {
      return saved;
    }
    safeWriteJson(CONTACTS_KEY, DEFAULT_CONTACTS);
    return DEFAULT_CONTACTS;
  },

  addContact(displayName: string, phoneNumber: string, label = 'Mobile'): ContactMatch[] {
    const cleanName = InputSanitizer.sanitizeCommandText(displayName).slice(0, 80);
    const cleanNumber = phoneNumber.trim();
    const cleanLabel = InputSanitizer.sanitizeQueryParam(label).slice(0, 30) || 'Mobile';
    if (!cleanName || !PhoneNumberValidator.isValid(cleanNumber)) {
      return this.getAll();
    }
    const current = this.getAll();
    const next: ContactMatch[] = [
      {
        id: `c-${Date.now()}`,
        displayName: cleanName,
        phoneNumbers: [{ number: cleanNumber, label: cleanLabel }],
      },
      ...current,
    ];
    safeWriteJson(CONTACTS_KEY, next);
    return next;
  },

  deleteContact(id: string): ContactMatch[] {
    const next = this.getAll().filter((c) => c.id !== id);
    safeWriteJson(CONTACTS_KEY, next);
    return next;
  },

  searchContacts(
    query: string,
    hasReadPermission: boolean
  ):
    | { status: 'PermissionDenied' }
    | { status: 'Success'; contacts: ContactMatch[] } {
    if (!hasReadPermission) {
      return { status: 'PermissionDenied' };
    }
    const cleanQuery = query.trim().toLowerCase().replace(/\s+/g, ' ');
    if (!cleanQuery) {
      return { status: 'Success', contacts: [] };
    }
    const all = this.getAll();
    const substringMatches = all.filter((c) =>
      c.displayName.toLowerCase().replace(/\s+/g, ' ').includes(cleanQuery)
    );
    if (substringMatches.length > 0) {
      return { status: 'Success', contacts: substringMatches };
    }

    // Fuzzy similar-spelling fallback (e.g. "Rahool" -> Rahul Sharma/Verma, "Rahul Shrma" -> Rahul Sharma)
    const queryWords = cleanQuery.split(' ').filter((w) => w.length >= 2);
    const fuzzyMatches = all
      .map((c) => {
        const normName = c.displayName.toLowerCase().replace(/\s+/g, ' ').trim();
        const nameWords = normName.split(' ').filter(Boolean);
        const fullDist = levenshteinDistance(cleanQuery, normName);
        const fullThreshold = normName.length >= 6 ? 2 : 1;
        let best = fullDist <= fullThreshold ? fullDist : Infinity;

        if (queryWords.length === nameWords.length && queryWords.length > 1) {
          let totalDist = 0;
          let allClose = true;
          for (let i = 0; i < queryWords.length; i++) {
            const d = levenshteinDistance(queryWords[i], nameWords[i]);
            const maxW = Math.max(queryWords[i].length, nameWords[i].length) >= 6 ? 2 : 1;
            if (d > maxW) {
              allClose = false;
              break;
            }
            totalDist += d;
          }
          if (allClose && totalDist < best) best = totalDist;
        }

        for (const qw of queryWords) {
          if (qw.length < 3) continue;
          const maxW = qw.length >= 6 ? 2 : 1;
          for (const nw of nameWords) {
            if (nw.length < 3) continue;
            const d = levenshteinDistance(qw, nw);
            if (d <= maxW && d < best) best = d;
          }
        }
        return { contact: c, dist: best };
      })
      .filter((entry) => Number.isFinite(entry.dist))
      .sort((a, b) => a.dist - b.dist)
      .map((entry) => entry.contact);

    return { status: 'Success', contacts: fuzzyMatches };
  },
};

export const OfflineCommandRepository = {
  launchSystemApp(
    target: SystemAppTarget | null,
    appName: string,
    language: AssistantLanguage
  ): CommandExecutionResult {
    if (!target) {
      return {
        type: 'Failure',
        message: pick(language, `${appName} not found.`, `${appName} नहीं मिला।`),
        isOffline: true,
      };
    }

    if (target.inAppAction === 'CAMERA') {
      return this.openCamera(language);
    }
    if (target.inAppAction === 'SETTINGS') {
      return this.openSettings(language);
    }
    if (target.inAppAction === 'FILES') {
      return this.openFiles(language);
    }
    if (target.inAppAction === 'PHONE' || target.inAppAction === 'CONTACTS') {
      return {
        type: 'SpokenResponse',
        message: pick(language, 'Say a name to call.', 'कॉल के लिए नाम बोलें।'),
        isOffline: true,
      };
    }

    if (target.webUrl) {
      return {
        type: 'SpokenResponse',
        message: pick(language, `Opening ${target.displayName}.`, `${target.displayName} खुल रहा है।`),
        isOffline: true,
        actionUrl: target.webUrl,
        actionLabel: pick(language, `Open ${target.displayName}`, `${target.displayName} खोलें`),
      };
    }

    return {
      type: 'SpokenResponse',
      message: pick(language, `Opening ${target.displayName}.`, `${target.displayName} खुल रहा है।`),
      isOffline: true,
    };
  },

  openCamera(language: AssistantLanguage): CommandExecutionResult {
    return {
      type: 'SpokenResponse',
      message: pick(language, 'Opening camera.', 'कैमरा खुल रहा है।'),
      isOffline: true,
      inAppAction: 'CAMERA',
    };
  },

  openSettings(language: AssistantLanguage): CommandExecutionResult {
    return {
      type: 'SpokenResponse',
      message: pick(language, 'Opening settings.', 'सेटिंग्स खुल रही हैं।'),
      isOffline: true,
      inAppAction: 'SETTINGS',
    };
  },

  openFiles(language: AssistantLanguage): CommandExecutionResult {
    return {
      type: 'SpokenResponse',
      message: pick(language, 'Opening files.', 'फाइल्स खुल रही हैं।'),
      isOffline: true,
      inAppAction: 'FILES',
    };
  },

  checkNetworkStatus(networkState: NetworkState, language: AssistantLanguage): CommandExecutionResult {
    return {
      type: 'SpokenResponse',
      message: networkStatusMessage(language, networkState),
      isOffline: true,
    };
  },

  getTimeDate(language: AssistantLanguage): CommandExecutionResult {
    const now = new Date();
    const timeStr = now.toLocaleTimeString('en-IN', {
      hour: 'numeric',
      minute: '2-digit',
      hour12: true,
    });
    const enDateStr = now.toLocaleDateString('en-IN', {
      weekday: 'short',
      day: 'numeric',
      month: 'short',
    });
    const hiDateStr = now.toLocaleDateString('hi-IN', {
      day: 'numeric',
      month: 'long',
    });
    return {
      type: 'SpokenResponse',
      message: pick(language, `It's ${timeStr}, ${enDateStr}.`, `अभी ${timeStr} बजे हैं, ${hiDateStr}।`),
      isOffline: true,
    };
  },

  buildTelUri(phoneNumber: string): string {
    const normalized = PhoneNumberValidator.normalize(phoneNumber);
    return `tel:${encodeURIComponent(normalized)}`;
  },

  answerIncomingCall(
    language: AssistantLanguage,
    hasAnswerPermission = true
  ): CommandExecutionResult {
    if (!hasAnswerPermission) {
      return {
        type: 'NeedsPermission',
        permission: 'ANSWER_PHONE_CALLS',
        reason: pick(
          language,
          'Allow answer phone calls access to pick up calls by voice.',
          'आवाज़ से कॉल उठाने के लिए कॉल अनुमति दें।'
        ),
      };
    }
    return {
      type: 'SpokenResponse',
      message: pick(language, 'Picking up.', 'कॉल उठा रही हूँ।'),
      isOffline: true,
    };
  },

  rejectIncomingCall(
    language: AssistantLanguage,
    hasAnswerPermission = true
  ): CommandExecutionResult {
    if (!hasAnswerPermission) {
      return {
        type: 'NeedsPermission',
        permission: 'ANSWER_PHONE_CALLS',
        reason: pick(
          language,
          'Allow answer phone calls access to reject calls by voice.',
          'आवाज़ से कॉल काटने के लिए कॉल अनुमति दें।'
        ),
      };
    }
    return {
      type: 'SpokenResponse',
      message: pick(language, 'Call rejected.', 'कॉल काट दी।'),
      isOffline: true,
    };
  },

  executeWebIntent(intent: CommandIntent, language: AssistantLanguage): CommandExecutionResult {
    if (intent.type === 'WebSearch') {
      const safeQuery = InputSanitizer.sanitizeQueryParam(intent.query);
      const encoded = encodeURIComponent(safeQuery);
      if (intent.engine === 'GOOGLE') {
        return {
          type: 'SpokenResponse',
          message: pick(language, `Searching ${intent.query}.`, `${intent.query} खोज रही हूँ।`),
          isOffline: false,
          actionUrl: `https://www.google.com/search?q=${encoded}`,
          actionLabel: pick(language, 'Open Google Results', 'गूगल परिणाम खोलें'),
        };
      }
      if (intent.engine === 'YOUTUBE') {
        return {
          type: 'SpokenResponse',
          message: pick(language, `YouTube: ${intent.query}.`, `यूट्यूब: ${intent.query}।`),
          isOffline: false,
          actionUrl: `https://www.youtube.com/results?search_query=${encoded}`,
          actionLabel: pick(language, 'Open YouTube Results', 'यूट्यूब परिणाम खोलें'),
        };
      }
      return {
        type: 'SpokenResponse',
        message: pick(language, `Maps: ${intent.query}.`, `मैप्स: ${intent.query}।`),
        isOffline: false,
        actionUrl: `https://www.google.com/maps/search/?api=1&query=${encoded}`,
        actionLabel: pick(language, 'Open Google Maps', 'गूगल मैप्स खोलें'),
      };
    }

    if (intent.type === 'OpenUrl') {
      const safeUrl = InputSanitizer.validateExternalWebUrl(intent.url);
      if (!safeUrl) {
        return {
          type: 'Failure',
          message: pick(language, 'Invalid URL.', 'अमान्य URL।'),
          isOffline: false,
        };
      }
      return {
        type: 'SpokenResponse',
        message: pick(language, 'Opening link.', 'लिंक खुल रहा है।'),
        isOffline: false,
        actionUrl: safeUrl,
        actionLabel: pick(language, 'Open Link', 'लिंक खोलें'),
      };
    }

    return {
      type: 'Failure',
      message: pick(language, 'Unsupported command.', 'कमांड सपोर्टेड नहीं है।'),
      isOffline: false,
    };
  },
};

export const OnlineAIRepository = {
  async askAssistant(
    query: string,
    language: AssistantLanguage,
    backendUrl: string
  ): Promise<{ ok: true; reply: string } | { ok: false; userMessage: string }> {
    const security = DeviceSecurityChecker.assess();
    if (security.isTamperSuspected) {
      return {
        ok: false,
        userMessage: pick(
          language,
          'Online AI requests are blocked because app integrity checks failed. Offline device commands remain available.',
          'ऐप सुरक्षा जांच विफल होने के कारण ऑनलाइन AI अनुरोध रोक दिए गए हैं। ऑफ़लाइन कमांड अभी भी उपलब्ध हैं।'
        ),
      };
    }

    const rawUrl = (backendUrl || '').trim() || SecureStorageRepository.getAiBackendUrl();
    const targetUrl = InputSanitizer.validateHttpsUrl(rawUrl);
    if (!targetUrl) {
      return {
        ok: false,
        userMessage: pick(
          language,
          'A valid HTTPS AI backend URL is not configured. Add an https:// endpoint in Settings. All offline commands still work.',
          'मान्य HTTPS AI बैकएंड URL सेट नहीं है। सेटिंग्स में https:// एंडपॉइंट जोड़ें। सभी ऑफ़लाइन कमांड काम करते रहेंगे।'
        ),
      };
    }

    const sanitizedQuery = InputSanitizer.sanitizeCommandText(query);
    if (!sanitizedQuery) {
      return {
        ok: false,
        userMessage: pick(language, 'Empty query cannot be processed.', 'खाली प्रश्न प्रोसेस नहीं किया जा सकता।'),
      };
    }

    const controller = new AbortController();
    const timeoutId = window.setTimeout(() => controller.abort(), 15000);

    try {
      const headers: Record<string, string> = {
        'Content-Type': 'application/json',
        Accept: 'application/json',
      };
      const token = SecureStorageRepository.getAiAuthToken();
      if (token) {
        headers.Authorization = `Bearer ${token}`;
      }

      const res = await fetch(targetUrl, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          query: sanitizedQuery,
          language: LANGUAGE_META[language].speechLocaleTag,
        }),
        credentials: 'omit',
        redirect: 'error',
        referrerPolicy: 'no-referrer',
        cache: 'no-store',
        signal: controller.signal,
      });

      if (!res.ok) {
        return {
          ok: false,
          userMessage: pick(
            language,
            `The AI server returned an error (HTTP ${res.status}). Please try again later.`,
            `AI सर्वर से त्रुटि मिली (HTTP ${res.status})। कृपया बाद में पुनः प्रयास करें।`
          ),
        };
      }

      const contentType = res.headers.get('content-type') ?? '';
      if (contentType && !contentType.toLowerCase().includes('application/json')) {
        return {
          ok: false,
          userMessage: pick(
            language,
            'The AI server returned an unexpected response format.',
            'AI सर्वर से अमान्य प्रारूप में उत्तर मिला।'
          ),
        };
      }

      const rawBody = await res.text();
      if (rawBody.length > MAX_RESPONSE_BYTES) {
        return {
          ok: false,
          userMessage: pick(
            language,
            'The AI server response exceeded the safe size limit.',
            'AI सर्वर का उत्तर सुरक्षित आकार सीमा से अधिक है।'
          ),
        };
      }

      let data: {
        reply?: unknown;
        response?: unknown;
        answer?: unknown;
        error?: unknown;
      };
      try {
        data = JSON.parse(rawBody) as typeof data;
      } catch {
        return {
          ok: false,
          userMessage: pick(
            language,
            'The AI server returned invalid JSON.',
            'AI सर्वर से अमान्य JSON उत्तर मिला।'
          ),
        };
      }

      const pickString = (v: unknown): string => (typeof v === 'string' ? v.trim() : '');
      const replyText = pickString(data.reply) || pickString(data.response) || pickString(data.answer);
      const errorText = pickString(data.error);

      if (replyText) {
        return { ok: true, reply: InputSanitizer.sanitizeCommandText(replyText) };
      }
      if (errorText) {
        return { ok: false, userMessage: InputSanitizer.sanitizeCommandText(errorText) };
      }
      return {
        ok: false,
        userMessage: pick(
          language,
          'Received an empty response from the AI service.',
          'AI सेवा से खाली उत्तर मिला।'
        ),
      };
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        return {
          ok: false,
          userMessage: pick(
            language,
            'The AI request timed out. Please check your connection and try again.',
            'AI अनुरोध का समय समाप्त हो गया। कृपया इंटरनेट जांचें और फिर प्रयास करें।'
          ),
        };
      }
      return {
        ok: false,
        userMessage: pick(
          language,
          'Unable to reach the AI server over HTTPS. Check your connection or backend configuration.',
          'HTTPS के माध्यम से AI सर्वर से संपर्क नहीं हो सका। इंटरनेट या बैकएंड सेटिंग्स जांचें।'
        ),
      };
    } finally {
      window.clearTimeout(timeoutId);
    }
  },
};
