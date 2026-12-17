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

interface StoredSecrets {
  aiBackendUrl: string;
  authToken: string;
}

export const SecureStorageRepository = {
  getSecrets(): StoredSecrets {
    return safeReadJson<StoredSecrets>(SECRETS_KEY, {
      aiBackendUrl: DEFAULT_AI_BACKEND_URL,
      authToken: '',
    });
  },

  getAiBackendUrl(): string {
    return this.getSecrets().aiBackendUrl || DEFAULT_AI_BACKEND_URL;
  },

  getAiAuthToken(): string {
    return this.getSecrets().authToken || '';
  },

  setAiBackendUrl(url: string): boolean {
    const normalized = InputSanitizer.normalizeBackendUrlInput(url);
    const current = this.getSecrets();
    if (!normalized) {
      return safeWriteJson(SECRETS_KEY, { ...current, aiBackendUrl: '' });
    }
    const validated = InputSanitizer.validateHttpsUrl(normalized);
    if (!validated) return false;
    return safeWriteJson(SECRETS_KEY, { ...current, aiBackendUrl: validated });
  },

  setAiAuthToken(token: string): boolean {
    const clean = token.trim();
    if (!clean) return false;
    const current = this.getSecrets();
    return safeWriteJson(SECRETS_KEY, { ...current, authToken: clean });
  },

  clearSecrets(): boolean {
    return safeWriteJson(SECRETS_KEY, { aiBackendUrl: '', authToken: '' });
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
    return safeReadJson<VoiceHistoryItem[]>(HISTORY_KEY, []);
  },

  save(items: VoiceHistoryItem[]): void {
    safeWriteJson(HISTORY_KEY, items.slice(0, 50));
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
    const cleanName = displayName.trim();
    const cleanNumber = phoneNumber.trim();
    if (!cleanName || !PhoneNumberValidator.isValid(cleanNumber)) {
      return this.getAll();
    }
    const current = this.getAll();
    const next: ContactMatch[] = [
      {
        id: `c-${Date.now()}`,
        displayName: cleanName,
        phoneNumbers: [{ number: cleanNumber, label: label.trim() || 'Mobile' }],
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
    const cleanQuery = query.trim().toLowerCase();
    if (!cleanQuery) {
      return { status: 'Success', contacts: [] };
    }
    const matches = this.getAll().filter((c) =>
      c.displayName.toLowerCase().includes(cleanQuery)
    );
    return { status: 'Success', contacts: matches };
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

      const data = (await res.json()) as {
        reply?: string;
        response?: string;
        answer?: string;
        error?: string;
      };
      const replyText =
        data.reply?.trim() || data.response?.trim() || data.answer?.trim() || '';

      if (replyText) {
        return { ok: true, reply: InputSanitizer.sanitizeCommandText(replyText) };
      }
      if (data.error?.trim()) {
        return { ok: false, userMessage: InputSanitizer.sanitizeCommandText(data.error) };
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
