export type AssistantLanguage = 'ENGLISH' | 'HINDI';

export const LANGUAGE_META: Record<
  AssistantLanguage,
  { speechLocaleTag: string; displayName: string; shortCode: string }
> = {
  ENGLISH: {
    speechLocaleTag: 'en-IN',
    displayName: 'English',
    shortCode: 'EN',
  },
  HINDI: {
    speechLocaleTag: 'hi-IN',
    displayName: 'हिन्दी (Hindi)',
    shortCode: 'HI',
  },
};

export type AssistantStatus =
  | { type: 'Idle' }
  | { type: 'Listening'; rmsDb: number; partialText: string }
  | { type: 'Processing' }
  | { type: 'Speaking'; text: string }
  | { type: 'Error'; message: string };

export interface PendingCallRequest {
  displayName: string | null;
  phoneNumber: string;
  hasCallPermission: boolean;
}

export interface VoiceHistoryItem {
  id: string;
  query: string;
  response: string;
  isOffline: boolean;
  isError: boolean;
  timestampMillis: number;
  actionUrl?: string;
  actionLabel?: string;
}

export interface AssistantSettings {
  preferredLanguage: AssistantLanguage;
  aiBackendUrl: string;
  hasAuthToken: boolean;
  autoSpeakResponses: boolean;
  preferDirectCall: boolean;
  wakeWordEnabled: boolean;
  darkModeOverride: boolean | null;
}

export type WebSearchEngine = 'GOOGLE' | 'YOUTUBE' | 'MAPS';

export interface SystemAppTarget {
  id: string;
  displayName: string;
  aliases: string[];
  webUrl?: string;
  inAppAction?: 'SETTINGS' | 'CAMERA' | 'FILES' | 'PHONE' | 'CONTACTS';
}

export const SYSTEM_APP_TARGETS: SystemAppTarget[] = [
  {
    id: 'PHONE',
    displayName: 'Phone',
    aliases: ['phone', 'dialer', 'call app', 'फोन', 'डायलर'],
    inAppAction: 'PHONE',
  },
  {
    id: 'CONTACTS',
    displayName: 'Contacts',
    aliases: ['contacts', 'contact', 'phonebook', 'कॉन्टैक्ट्स', 'संपर्क'],
    inAppAction: 'CONTACTS',
  },
  {
    id: 'MESSAGES',
    displayName: 'Messages',
    aliases: ['messages', 'message', 'sms', 'messaging', 'मैसेज', 'संदेश'],
    webUrl: 'https://messages.google.com/web',
  },
  {
    id: 'CAMERA',
    displayName: 'Camera',
    aliases: ['camera', 'cam', 'कैमरा'],
    inAppAction: 'CAMERA',
  },
  {
    id: 'GALLERY',
    displayName: 'Gallery',
    aliases: ['gallery', 'photos', 'google photos', 'गैलरी', 'फोटो'],
    webUrl: 'https://photos.google.com',
  },
  {
    id: 'GOOGLE_MAPS',
    displayName: 'Google Maps',
    aliases: ['google maps', 'maps', 'map', 'navigation', 'मैप्स', 'गूगल मैप्स', 'नक्शा'],
    webUrl: 'https://maps.google.com',
  },
  {
    id: 'YOUTUBE',
    displayName: 'YouTube',
    aliases: ['youtube', 'yt', 'यूट्यूब'],
    webUrl: 'https://www.youtube.com',
  },
  {
    id: 'WHATSAPP',
    displayName: 'WhatsApp',
    aliases: ['whatsapp', 'whats app', 'व्हाट्सएप', 'वाट्सएप'],
    webUrl: 'https://web.whatsapp.com',
  },
  {
    id: 'SETTINGS',
    displayName: 'Settings',
    aliases: ['settings', 'setting', 'सेटिंग्स', 'सेटिंग'],
    inAppAction: 'SETTINGS',
  },
  {
    id: 'FILES',
    displayName: 'Files',
    aliases: ['files', 'file manager', 'my files', 'फाइल्स', 'फाइल मैनेजर'],
    inAppAction: 'FILES',
  },
  {
    id: 'CALCULATOR',
    displayName: 'Calculator',
    aliases: ['calculator', 'calc', 'कैलकुलेटर'],
    webUrl: 'https://www.google.com/search?q=calculator',
  },
  {
    id: 'CLOCK',
    displayName: 'Clock',
    aliases: ['clock', 'alarm', 'timer', 'क्लॉक', 'अलार्म', 'घड़ी'],
    webUrl: 'https://www.google.com/search?q=timer',
  },
  {
    id: 'BROWSER',
    displayName: 'Browser',
    aliases: ['browser', 'chrome', 'google chrome', 'internet', 'ब्राउज़र', 'क्रोम'],
    webUrl: 'https://www.google.com',
  },
];

export function findSystemAppTarget(query: string): SystemAppTarget | null {
  const normalized = query.trim().toLowerCase();
  if (!normalized) return null;
  return (
    SYSTEM_APP_TARGETS.find((target) =>
      target.aliases.some((alias) => normalized === alias || normalized.includes(alias))
    ) ?? null
  );
}

export type CommandIntent =
  | { type: 'CallContact'; contactQuery: string; directNumber: string | null; requiresInternet: false }
  | { type: 'AnswerCall'; requiresInternet: false }
  | { type: 'RejectCall'; requiresInternet: false }
  | { type: 'OpenApp'; appName: string; target: SystemAppTarget | null; requiresInternet: false }
  | { type: 'OpenCamera'; requiresInternet: false }
  | { type: 'OpenSettings'; requiresInternet: false }
  | { type: 'OpenFiles'; requiresInternet: false }
  | { type: 'CheckNetworkStatus'; requiresInternet: false }
  | { type: 'GetTimeDate'; requiresInternet: false }
  | { type: 'GetCreatorInfo'; requiresInternet: false }
  | { type: 'NavigatePlace'; query: string; requiresInternet: true }
  | { type: 'WebSearch'; query: string; engine: WebSearchEngine; requiresInternet: true }
  | { type: 'OpenUrl'; url: string; requiresInternet: true }
  | { type: 'AskAI'; prompt: string; requiresInternet: true }
  | { type: 'Unknown'; rawText: string; requiresInternet: false };

export interface VoiceCommand {
  rawText: string;
  language: AssistantLanguage;
  intent: CommandIntent;
}

export interface PhoneNumberEntry {
  number: string;
  label: string;
}

export interface ContactMatch {
  id: string;
  displayName: string;
  phoneNumbers: PhoneNumberEntry[];
}

export interface UserCoordinates {
  lat: number;
  lng: number;
}

export interface PlaceCandidate {
  id: string;
  displayName: string;
  formattedAddress: string;
  lat: number;
  lng: number;
  distanceKm: number | null;
  navigationUrl: string;
}

export interface NetworkState {
  isConnected: boolean;
  hasInternet: boolean;
  isWifi: boolean;
  isMobileData: boolean;
  simulatedOffline: boolean;
}

export interface SecurityAssessment {
  isDeviceRooted: boolean;
  isDebuggerAttached: boolean;
  isDebuggableFlagSet: boolean;
  isTamperSuspected: boolean;
  isSecureStorageAvailable: boolean;
  hasWarnings: boolean;
}

export type PermissionName =
  | 'RECORD_AUDIO'
  | 'READ_CONTACTS'
  | 'CALL_PHONE'
  | 'READ_PHONE_STATE'
  | 'ANSWER_PHONE_CALLS';

export interface PermissionStatusSnapshot {
  recordAudioGranted: boolean;
  readContactsGranted: boolean;
  callPhoneGranted: boolean;
  readPhoneStateGranted: boolean;
  answerPhoneCallsGranted: boolean;
}

export interface PermissionPromptState {
  permission: PermissionName;
  title: string;
  rationale: string;
  isPermanentlyDenied: boolean;
}

export type CommandExecutionResult =
  | {
      type: 'SpokenResponse';
      message: string;
      isOffline: boolean;
      actionUrl?: string;
      actionLabel?: string;
      inAppAction?: 'SETTINGS' | 'CAMERA' | 'FILES';
    }
  | {
      type: 'NeedsContactSelection';
      query: string;
      matches: ContactMatch[];
      promptMessage: string;
    }
  | {
      type: 'NeedsPlaceSelection';
      query: string;
      candidates: PlaceCandidate[];
      promptMessage: string;
      userCoords: UserCoordinates | null;
    }
  | {
      type: 'NeedsCallConfirmation';
      request: PendingCallRequest;
      promptMessage: string;
    }
  | {
      type: 'NeedsPermission';
      permission: PermissionName;
      reason: string;
    }
  | {
      type: 'OfflineUnsupported';
      message: string;
    }
  | {
      type: 'Failure';
      message: string;
      isOffline: boolean;
    };

export type SecureSaveFeedback =
  | 'Idle'
  | 'UrlSaved'
  | 'InvalidHttpsUrl'
  | 'TokenSaved'
  | 'SecretsCleared'
  | 'StorageUnavailable';
