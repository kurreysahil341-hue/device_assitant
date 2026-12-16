import {
  AssistantLanguage,
  CommandIntent,
  ContactMatch,
  VoiceCommand,
  findSystemAppTarget,
} from './models';
import { InputSanitizer } from '../utils/inputSanitizer';
import { PhoneNumberValidator } from '../utils/phoneNumberValidator';
import { WakeWordDetector } from './wakeWordDetector';

const HINDI_UNICODE_REGEX = /[\u0900-\u097F]/;
const URL_REGEX =
  /(https?:\/\/\S+|www\.\S+|\b[a-zA-Z0-9-]+\.(com|org|net|in|co\.in|io|dev|edu|gov)\b(\/\S*)?)/i;

function isNetworkStatusQuery(lower: string): boolean {
  const triggers = [
    'internet is connected',
    'is internet connected',
    'internet connected',
    'check internet',
    'check network',
    'network status',
    'wifi connected',
    'is wifi on',
    'am i online',
    'am i offline',
    'internet status',
    'इंटरनेट',
    'नेटवर्क',
    'वाईफाई',
    'online hai',
    'internet chal raha',
  ];
  return triggers.some((t) => lower.includes(t));
}

function isTimeDateQuery(lower: string): boolean {
  const clean = lower.replace(/[.,!?।]+$/g, '').trim();
  const exactTriggers = [
    'time',
    'date',
    'time and date',
    'date and time',
    'समय',
    'तारीख',
    'टाइम',
    'समय और तारीख',
  ];
  if (exactTriggers.includes(clean)) return true;

  const phraseTriggers = [
    'what time',
    'what is the time',
    "what's the time",
    'current time',
    'tell me the time',
    'tell me time',
    'time please',
    'today date',
    "today's date",
    'todays date',
    'what is the date',
    "what's the date",
    "what is today's date",
    'current date',
    'time kya',
    'kya time',
    'kitne baje',
    'kitna baja',
    'samay kya',
    'aaj ki tarikh',
    'aaj kya tarikh',
    'aaj kaun si tarikh',
    'tarikh kya',
    'aaj ka din',
    'समय क्या',
    'कितने बजे',
    'कितना बजा',
    'टाइम क्या',
    'क्या टाइम',
    'आज की तारीख',
    'आज क्या तारीख',
    'तारीख क्या',
  ];
  return phraseTriggers.some((t) => clean.includes(t));
}

function stripPolitePrefix(text: string): string {
  const polite = ['please ', 'plz ', 'kindly ', 'zara ', 'जरा ', 'कृपया '];
  const current = text.trim();
  const lower = current.toLowerCase();
  for (const p of polite) {
    if (lower.startsWith(p)) {
      return current.slice(p.length).trim();
    }
  }
  return current;
}

function parseCallIntent(original: string, lower: string): CommandIntent | null {
  const candidate = stripPolitePrefix(original);
  const candidateLower = candidate.toLowerCase();

  const englishPrefixes = [
    'make a call to ',
    'call lagao ',
    'phone lagao ',
    'call karo ',
    'phone karo ',
    'call ',
    'dial ',
    'phone ',
    'ring ',
  ];
  const hindiSuffixes = [
    ' को कॉल कर दो',
    ' को कॉल लगा दो',
    ' को कॉल करो',
    ' को कॉल लगाओ',
    ' को कॉल कर',
    ' को कॉल',
    ' को फोन कर दो',
    ' को फोन लगा दो',
    ' को फोन करो',
    ' को फोन लगाओ',
    ' को फोन कर',
    ' को फोन',
    ' पर कॉल कर दो',
    ' पर कॉल करो',
    ' ko call kar do',
    ' ko call laga do',
    ' ko call karo',
    ' ko call lagao',
    ' ko call kar',
    ' ko call',
    ' ko phone kar do',
    ' ko phone karo',
    ' ko phone lagao',
    ' ko phone kar',
    ' ko phone',
    ' par call karo',
  ];
  const hindiPrefixes = [
    'कॉल लगाओ ',
    'फोन लगाओ ',
    'फ़ोन लगाओ ',
    'कॉल करो ',
    'फोन करो ',
    'कॉल ',
    'फ़ोन ',
    'फोन ',
    'डायल ',
  ];

  let target: string | null = null;

  for (const prefix of englishPrefixes) {
    if (candidateLower.startsWith(prefix)) {
      target = candidate.slice(prefix.length).trim();
      break;
    }
  }

  if (target === null) {
    for (const prefix of hindiPrefixes) {
      if (candidateLower.startsWith(prefix)) {
        target = candidate.slice(prefix.length).trim();
        break;
      }
    }
  }

  if (target === null) {
    for (const suffix of hindiSuffixes) {
      if (candidateLower.endsWith(suffix)) {
        target = candidate.slice(0, candidate.length - suffix.length).trim();
        break;
      }
    }
  }

  if (target === null && (lower === 'call' || lower === 'dial')) {
    return {
      type: 'CallContact',
      contactQuery: '',
      directNumber: null,
      requiresInternet: false,
    };
  }

  if (target === null) return null;

  const cleanedTarget = target
    .replace(/^to\s+/i, '')
    .replace(/\s+please$/i, '')
    .replace(/\s+(?:ko|को)$/i, '')
    .trim();

  const extractedNumber = PhoneNumberValidator.extractPhoneNumber(cleanedTarget);
  const hasLetters = /[a-zA-Z\u0900-\u097F]/.test(cleanedTarget);
  const digitCount = (cleanedTarget.match(/\d/g) ?? []).length;

  if (extractedNumber !== null && !hasLetters) {
    return {
      type: 'CallContact',
      contactQuery: extractedNumber,
      directNumber: extractedNumber,
      requiresInternet: false,
    };
  }

  return {
    type: 'CallContact',
    contactQuery: cleanedTarget,
    directNumber: extractedNumber && digitCount >= 7 ? extractedNumber : null,
    requiresInternet: false,
  };
}

function parseWebSearchIntent(original: string, lower: string): CommandIntent | null {
  const ytPatterns = [
    /^(?:search\s+)?youtube\s+(?:for\s+)?(.+)$/i,
    /^search\s+(.+?)\s+on\s+youtube$/i,
    /^(.+?)\s+(?:यूट्यूब|youtube)\s+(?:पर|par)\s+(?:सर्च|search)\s+(?:करो|karo)$/i,
  ];
  for (const regex of ytPatterns) {
    const match = original.match(regex);
    if (match?.[1]?.trim()) {
      return {
        type: 'WebSearch',
        query: match[1].trim(),
        engine: 'YOUTUBE',
        requiresInternet: true,
      };
    }
  }

  const mapsPatterns = [
    /^(?:search\s+)?(?:google\s+)?maps\s+(?:for\s+)?(.+)$/i,
    /^search\s+(.+?)\s+on\s+(?:google\s+)?maps$/i,
    /^navigate\s+to\s+(.+)$/i,
  ];
  for (const regex of mapsPatterns) {
    const match = original.match(regex);
    if (match?.[1]?.trim()) {
      return {
        type: 'WebSearch',
        query: match[1].trim(),
        engine: 'MAPS',
        requiresInternet: true,
      };
    }
  }

  const googlePatterns = [
    /^search\s+(?:on\s+)?google\s+(?:for\s+)?(.+)$/i,
    /^search\s+(.+?)\s+on\s+google$/i,
    /^google\s+(?:search\s+)?(.+)$/i,
    /^search\s+(?:for\s+)?(.+)$/i,
    /^(?:गूगल|google)\s+(?:पर|par)\s+(.+?)\s+(?:सर्च|search)\s*(?:करो|karo)?$/i,
    /^(.+?)\s+(?:गूगल|google)\s+(?:पर|par)\s+(?:सर्च|search)\s*(?:करो|karo)?$/i,
  ];
  for (const regex of googlePatterns) {
    const match = original.match(regex);
    if (match?.[1]?.trim() && !lower.startsWith('search contact')) {
      return {
        type: 'WebSearch',
        query: match[1].trim(),
        engine: 'GOOGLE',
        requiresInternet: true,
      };
    }
  }

  return null;
}

function parseOpenUrlIntent(original: string, lower: string): CommandIntent | null {
  const isOpenCommand =
    lower.startsWith('open ') ||
    lower.startsWith('go to ') ||
    lower.startsWith('visit ') ||
    lower.includes('website') ||
    lower.startsWith('http://') ||
    lower.startsWith('https://');

  if (!isOpenCommand) return null;

  const match = original.match(URL_REGEX);
  if (!match?.[0]) return null;

  const rawUrl = match[0].trim().replace(/[.,!?]+$/, '');
  const validatedUrl = InputSanitizer.validateExternalWebUrl(rawUrl);
  if (!validatedUrl) return null;

  return {
    type: 'OpenUrl',
    url: validatedUrl,
    requiresInternet: true,
  };
}

function parseOpenAppIntent(original: string): CommandIntent | null {
  const candidate = stripPolitePrefix(original);
  const candidateLower = candidate.toLowerCase();

  const prefixes = [
    'open ',
    'launch ',
    'start ',
    'run ',
    'chalu karo ',
    'kholo ',
    'khol do ',
    'खोलो ',
    'चालू करो ',
  ];
  const hindiSuffixes = [
    ' को खोल दो',
    ' को खोलो',
    ' खोल दो',
    ' खोलो',
    ' खोले',
    ' चालू कर दो',
    ' चालू करो',
    ' चालू कर',
    ' चला दो',
    ' चलाओ',
    ' ऑन कर दो',
    ' ऑन करो',
    ' ओपन करो',
    ' ko khol do',
    ' ko kholo',
    ' khol do',
    ' kholo',
    ' khol',
    ' chalu kar do',
    ' chalu karo',
    ' chalu kar',
    ' chala do',
    ' chalao',
    ' open kar do',
    ' open karo',
    ' on kar do',
    ' on karo',
  ];

  let appQuery: string | null = null;
  for (const prefix of prefixes) {
    if (candidateLower.startsWith(prefix)) {
      appQuery = candidate.slice(prefix.length).trim();
      break;
    }
  }
  if (appQuery === null) {
    for (const suffix of hindiSuffixes) {
      if (candidateLower.endsWith(suffix)) {
        appQuery = candidate.slice(0, candidate.length - suffix.length).trim();
        break;
      }
    }
  }
  if (appQuery === null) return null;

  const cleaned = appQuery
    .replace(/^the\s+/i, '')
    .replace(/\s+(?:app|ऐप)$/i, '')
    .replace(/\s+(?:ko|को)$/i, '')
    .trim();
  if (!cleaned) return null;

  const target = findSystemAppTarget(cleaned);
  if (target?.id === 'CAMERA') {
    return { type: 'OpenCamera', requiresInternet: false };
  }
  if (target?.id === 'SETTINGS') {
    return { type: 'OpenSettings', requiresInternet: false };
  }
  if (target?.id === 'FILES') {
    return { type: 'OpenFiles', requiresInternet: false };
  }
  return {
    type: 'OpenApp',
    appName: cleaned,
    target,
    requiresInternet: false,
  };
}

export const CommandProcessor = {
  detectLanguage(text: string, preferred: AssistantLanguage): AssistantLanguage {
    return HINDI_UNICODE_REGEX.test(text) ? 'HINDI' : preferred;
  },

  parseIntent(rawText: string): CommandIntent {
    const text = InputSanitizer.sanitizeCommandText(rawText);
    if (!text) {
      return { type: 'Unknown', rawText: text, requiresInternet: false };
    }
    const lower = text.toLowerCase();

    if (isNetworkStatusQuery(lower)) {
      return { type: 'CheckNetworkStatus', requiresInternet: false };
    }

    if (isTimeDateQuery(lower)) {
      return { type: 'GetTimeDate', requiresInternet: false };
    }

    const answerClean = lower.replace(/[.,!?।]+$/g, '').trim();
    const answerTriggers = [
      'pickup',
      'pick up',
      'pick up call',
      'pick up the call',
      'answer',
      'answer call',
      'answer the call',
      'receive',
      'receive call',
      'take call',
      'accept',
      'accept call',
      'uthao',
      'call uthao',
      'phone uthao',
      'receive karo',
      'call receive karo',
      'उठाओ',
      'कॉल उठाओ',
      'फ़ोन उठाओ',
      'फोन उठाओ',
      'रिसीव करो',
      'कॉल रिसीव करो',
      'कॉल उठा लो',
      'फोन उठा लो',
    ];
    if (answerTriggers.includes(answerClean)) {
      return { type: 'AnswerCall', requiresInternet: false };
    }

    const rejectTriggers = [
      'reject',
      'reject call',
      'decline',
      'decline call',
      'cut call',
      'cut the call',
      'hang up',
      'hangup',
      'kaat do',
      'call kaat do',
      'phone kaat do',
      'काटो',
      'कॉल काटो',
      'कॉल काट दो',
      'फोन काट दो',
    ];
    if (rejectTriggers.includes(answerClean)) {
      return { type: 'RejectCall', requiresInternet: false };
    }

    const callIntent = parseCallIntent(text, lower);
    if (callIntent) return callIntent;

    const webSearchIntent = parseWebSearchIntent(text, lower);
    if (webSearchIntent) return webSearchIntent;

    const openUrlIntent = parseOpenUrlIntent(text, lower);
    if (openUrlIntent) return openUrlIntent;

    const openAppIntent = parseOpenAppIntent(text);
    if (openAppIntent) return openAppIntent;

    return { type: 'AskAI', prompt: text, requiresInternet: true };
  },

  process(rawText: string, preferredLanguage: AssistantLanguage): VoiceCommand {
    const sanitized = InputSanitizer.sanitizeCommandText(rawText);
    const wakeMatch = WakeWordDetector.detect(sanitized);
    const effectiveText =
      wakeMatch.matched && wakeMatch.trailingCommand
        ? wakeMatch.trailingCommand
        : sanitized;
    const language = this.detectLanguage(effectiveText, preferredLanguage);
    const intent = this.parseIntent(effectiveText);
    return { rawText: effectiveText, language, intent };
  },

  parseVoiceConfirmation(rawText: string): 'YES' | 'NO' | null {
    const clean = InputSanitizer.sanitizeCommandText(rawText).toLowerCase();
    if (!clean) return null;

    const yesWords = [
      'yes',
      'yeah',
      'yep',
      'ok',
      'okay',
      'sure',
      'confirm',
      'call',
      'call now',
      'do it',
      'go ahead',
      'haan',
      'ha',
      'han',
      'ji',
      'karo',
      'call karo',
      'हाँ',
      'हां',
      'जी',
      'ठीक है',
      'कॉल करो',
      'कर दो',
    ];
    const noWords = [
      'no',
      'nope',
      'nah',
      'cancel',
      'stop',
      'dont',
      "don't",
      'never mind',
      'nahi',
      'na',
      'mat',
      'mat kar',
      'mat karo',
      'rehne de',
      'ना',
      'नहीं',
      'रद्द',
      'रद्द करो',
      'मत कर',
      'मत करो',
      'रहने दे',
    ];

    if (noWords.some((w) => clean === w || clean.includes(w))) return 'NO';
    if (yesWords.some((w) => clean === w || clean.includes(w))) return 'YES';
    return null;
  },

  parseContactSelectionChoice(
    rawText: string,
    matches: ContactMatch[]
  ): ContactMatch | null {
    const clean = InputSanitizer.sanitizeCommandText(rawText).toLowerCase();
    if (!clean || matches.length === 0) return null;

    const ordinalMatchers: Array<{ index: number; tokens: string[] }> = [
      { index: 0, tokens: ['1', 'one', 'first', '1st', 'पहला', 'एक', 'pehla'] },
      { index: 1, tokens: ['2', 'two', 'second', '2nd', 'दूसरा', 'दो', 'doosra', 'dusra'] },
      { index: 2, tokens: ['3', 'three', 'third', '3rd', 'तीसरा', 'तीन', 'teesra'] },
      { index: 3, tokens: ['4', 'four', 'fourth', '4th', 'चौथा', 'चार', 'chautha'] },
    ];

    for (const item of ordinalMatchers) {
      if (
        item.index < matches.length &&
        item.tokens.some((t) => clean === t || clean.split(/\s+/).includes(t))
      ) {
        return matches[item.index];
      }
    }

    return (
      matches.find((m) => clean.includes(m.displayName.toLowerCase())) ?? null
    );
  },

  isNainaOffCommand(rawText: string): boolean {
    const sanitized = InputSanitizer.sanitizeCommandText(rawText);
    const wakeMatch = WakeWordDetector.detect(sanitized);
    const effective = (wakeMatch.matched ? wakeMatch.trailingCommand : sanitized)
      .toLowerCase()
      .replace(/[.,!?।]+$/g, '')
      .trim();
    if (!effective) return false;
    const offTriggers = [
      'off',
      'turn off',
      'go off',
      'go to sleep',
      'sleep',
      'sleep mode',
      'deactivate',
      'pause',
      'mute',
      'standby',
      'stand by',
      'shut down',
      'stop listening',
      'band ho ja',
      'band ho jao',
      'band ho',
      'band kar',
      'band karo',
      'band kar do',
      'off ho ja',
      'off ho jao',
      'off karo',
      'so ja',
      'so jao',
      'chup ho ja',
      'chup raho',
      'बंद हो जा',
      'बंद हो जाओ',
      'बंद हो',
      'बंद करो',
      'बंद कर दो',
      'ऑफ हो जा',
      'ऑफ हो जाओ',
      'सो जा',
      'सो जाओ',
      'चुप हो जा',
    ];
    return offTriggers.some((t) => effective === t);
  },

  isNainaOnCommand(rawText: string): boolean {
    const sanitized = InputSanitizer.sanitizeCommandText(rawText);
    const wakeMatch = WakeWordDetector.detect(sanitized);
    const effective = (wakeMatch.matched ? wakeMatch.trailingCommand : sanitized)
      .toLowerCase()
      .replace(/[.,!?।]+$/g, '')
      .trim();
    if (!effective) return false;
    const onTriggers = [
      'on',
      'turn on',
      'on ho',
      'on ho ja',
      'on ho jao',
      'on karo',
      'chalu ho',
      'chalu ho ja',
      'chalu ho jao',
      'chalu karo',
      'shuru ho ja',
      'shuru karo',
      'activate',
      'activate ho ja',
      'wake up',
      'uth ja',
      'utho',
      'jago',
      'jag jao',
      'start',
      'resume',
      'unmute',
      'wapas aao',
      'ऑन हो जा',
      'ऑन हो जाओ',
      'ऑन हो',
      'ऑन करो',
      'चालू हो जा',
      'चालू हो जाओ',
      'चालू करो',
      'शुरू हो जा',
      'शुरू करो',
      'उठ जा',
      'जागो',
      'एक्टिवेट हो जा',
      'एक्टिवेट',
    ];
    return onTriggers.some((t) => effective === t);
  },

  parseInterruptCommand(
    rawText: string
  ): { interrupted: boolean; trailingCommand: string } {
    const sanitized = InputSanitizer.sanitizeCommandText(rawText);
    const wakeMatch = WakeWordDetector.detect(sanitized);
    const effective = (wakeMatch.matched && wakeMatch.trailingCommand
      ? wakeMatch.trailingCommand
      : sanitized
    )
      .replace(/^[.,!?।\s]+|[.,!?।\s]+$/g, '')
      .trim();
    if (!effective) return { interrupted: false, trailingCommand: '' };

    const interruptPrefixes = [
      'nahi nahi',
      'nahi-nahi',
      'no no',
      'nope nope',
      'are nahi',
      'ruko nahi',
      'nahi',
      'mat karo',
      'ruko',
      'cancel',
      'chhodo',
      'rehne do',
      'wait',
      'नहीं नहीं',
      'नहीं-नहीं',
      'अरे नहीं',
      'रुको नहीं',
      'नहीं',
      'मत करो',
      'रुको',
      'छोड़ो',
      'रहने दो',
    ];

    const lower = effective.toLowerCase();
    for (const prefix of interruptPrefixes) {
      if (lower === prefix) {
        return { interrupted: true, trailingCommand: '' };
      }
      if (lower.startsWith(`${prefix} `)) {
        const rest = effective.slice(prefix.length).replace(/^[,.\s]+/, '').trim();
        return { interrupted: true, trailingCommand: rest };
      }
    }
    return { interrupted: false, trailingCommand: '' };
  },

  parseIncomingCallDecision(rawText: string): 'ANSWER' | 'REJECT' | null {
    const clean = InputSanitizer.sanitizeCommandText(rawText)
      .toLowerCase()
      .replace(/[.,!?।]+$/g, '')
      .trim();
    if (!clean) return null;

    const rejectWords = [
      'reject',
      'reject call',
      'decline',
      'decline call',
      'cut',
      'cut call',
      'hang up',
      'hangup',
      'kaat do',
      'call kaat do',
      'phone kaat do',
      'काटो',
      'कॉल काटो',
      'कॉल काट दो',
      'फोन काट दो',
    ];
    if (rejectWords.includes(clean)) return 'REJECT';

    const answerWords = [
      'pickup',
      'pick up',
      'pick up call',
      'pick up the call',
      'answer',
      'answer call',
      'answer the call',
      'receive',
      'receive call',
      'take call',
      'accept',
      'accept call',
      'uthao',
      'call uthao',
      'phone uthao',
      'receive karo',
      'call receive karo',
      'उठाओ',
      'कॉल उठाओ',
      'फ़ोन उठाओ',
      'फोन उठाओ',
      'रिसीव करो',
      'कॉल रिसीव करो',
      'कॉल उठा लो',
      'फोन उठा लो',
    ];
    if (answerWords.includes(clean)) return 'ANSWER';

    const confirm = this.parseVoiceConfirmation(clean);
    if (confirm === 'YES') return 'ANSWER';
    if (confirm === 'NO') return 'REJECT';
    return null;
  },

  isStopSessionCommand(rawText: string): boolean {
    const clean = InputSanitizer.sanitizeCommandText(rawText)
      .toLowerCase()
      .replace(/[.,!?।]+$/g, '')
      .trim();
    if (!clean) return false;
    const stopTriggers = [
      'stop',
      'exit',
      'quit',
      'bye',
      'goodbye',
      'done',
      'that is all',
      "that's all",
      'thank you',
      'thanks',
      'bas',
      'shukriya',
      'dhanyawad',
      'बस',
      'धन्यवाद',
      'शुक्रिया',
    ];
    return stopTriggers.some((t) => clean === t);
  },
};
