import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AssistantLanguage,
  AssistantSettings,
  AssistantStatus,
  CommandExecutionResult,
  ContactMatch,
  NetworkState,
  PendingCallRequest,
  PermissionName,
  PermissionPromptState,
  PermissionStatusSnapshot,
  SecureSaveFeedback,
  VoiceHistoryItem,
} from './domain/models';
import { CommandProcessor } from './domain/commandProcessor';
import { executeCommand } from './domain/executeCommandUseCase';
import { WakeWordDetector } from './domain/wakeWordDetector';
import {
  ContactRepository,
  DeviceSecurityChecker,
  HistoryRepository,
  OfflineCommandRepository,
  PermissionRepository,
  SecureStorageRepository,
  SettingsRepository,
  readBrowserNetworkState,
} from './data/repositories';
import {
  TextToSpeechManager,
  WebSpeechController,
  WebWakeWordListener,
  playMicActivationChime,
} from './data/speechManagers';
import { pick } from './utils/bilingualTextProvider';
import { InputSanitizer } from './utils/inputSanitizer';
import { MainScreen } from './screens/MainScreen';
import { SettingsScreen } from './screens/SettingsScreen';

function buildPermissionPrompt(
  permission: PermissionName,
  language: AssistantLanguage,
  customReason?: string,
  isPermanentlyDenied = false
): PermissionPromptState {
  const title =
    permission === 'RECORD_AUDIO'
      ? pick(language, 'Microphone Access', 'माइक्रोफ़ोन अनुमति')
      : permission === 'READ_CONTACTS'
        ? pick(language, 'Contacts Access', 'कॉन्टैक्ट्स अनुमति')
        : permission === 'READ_PHONE_STATE'
          ? pick(language, 'Incoming Call Detection', 'इनकमिंग कॉल पहचान')
          : permission === 'ANSWER_PHONE_CALLS'
            ? pick(language, 'Answer / Reject Phone Calls', 'कॉल उठाएं / काटें')
            : pick(language, 'Direct Phone Calling', 'डायरेक्ट कॉल अनुमति');

  const rationale =
    customReason ??
    (permission === 'RECORD_AUDIO'
      ? pick(
          language,
          'Aether Voice needs microphone access to listen to your spoken Hindi and English commands.',
          'आपके हिंदी और अंग्रेज़ी वॉइस कमांड सुनने के लिए माइक्रोफ़ोन की अनुमति आवश्यक है।'
        )
      : permission === 'READ_CONTACTS'
        ? pick(
            language,
            'Contacts access lets the assistant find contacts locally on your device for offline calling. Contacts are never uploaded.',
            'ऑफ़लाइन कॉलिंग के लिए डिवाइस पर कॉन्टैक्ट्स खोजने हेतु यह अनुमति ज़रूरी है। कॉन्टैक्ट्स कभी अपलोड नहीं किए जाते।'
          )
        : permission === 'READ_PHONE_STATE'
          ? pick(
              language,
              'Phone state permission lets Naina automatically wake up and listen when an incoming call rings.',
              'इनकमिंग कॉल आते ही नैना को अपने आप सक्रिय होने के लिए फ़ोन स्टेट अनुमति ज़रूरी है।'
            )
          : permission === 'ANSWER_PHONE_CALLS'
            ? pick(
                language,
                'Allow answer phone calls access so Naina can pick up or reject calls when you say so.',
                'आपके बोलने पर कॉल उठाने या काटने के लिए कॉल अनुमति ज़रूरी है।'
              )
            : pick(
                language,
                'Phone call permission allows placing calls directly after your confirmation. Without it, the dialer screen will open instead.',
                'आपकी पुष्टि के बाद सीधे कॉल करने के लिए यह अनुमति ज़रूरी है। इसके बिना डायलर स्क्रीन खुलेगी।'
              ));

  return { permission, title, rationale, isPermanentlyDenied };
}

export function App() {
  const [route, setRoute] = useState<'main' | 'settings'>('main');
  const [settings, setSettings] = useState<AssistantSettings>(() => SettingsRepository.load());
  const [history, setHistory] = useState<VoiceHistoryItem[]>(() => HistoryRepository.load());
  const [contacts, setContacts] = useState<ContactMatch[]>(() => ContactRepository.getAll());
  const [permissions, setPermissions] = useState<PermissionStatusSnapshot>(() =>
    PermissionRepository.load()
  );
  const [simulatedOffline, setSimulatedOffline] = useState(false);
  const [networkState, setNetworkState] = useState<NetworkState>(() =>
    readBrowserNetworkState(false)
  );
  const [status, setStatus] = useState<AssistantStatus>({ type: 'Idle' });
  const [lastResponseText, setLastResponseText] = useState('');
  const [lastActionUrl, setLastActionUrl] = useState<string | undefined>(undefined);
  const [lastActionLabel, setLastActionLabel] = useState<string | undefined>(undefined);
  const [contactSelection, setContactSelection] = useState<{
    query: string;
    matches: ContactMatch[];
  } | null>(null);
  const [pendingCallRequest, setPendingCallRequest] = useState<PendingCallRequest | null>(
    null
  );
  const [activePermissionPrompt, setActivePermissionPrompt] =
    useState<PermissionPromptState | null>(null);
  const [saveFeedback, setSaveFeedback] = useState<SecureSaveFeedback>('Idle');
  const [cameraOpen, setCameraOpen] = useState(false);
  const [isWakeListeningActive, setIsWakeListeningActive] = useState(false);
  const [isHandsFreeActive, setIsHandsFreeActive] = useState(false);
  const [isNainaSleeping, setIsNainaSleeping] = useState(false);
  const [incomingCallRinging, setIncomingCallRinging] = useState(false);
  const [securityAssessment] = useState(() => DeviceSecurityChecker.assess());

  const lastPendingCallQueryRef = useRef<string | null>(null);
  const handsFreeSessionRef = useRef(false);
  const wakeChimePlayedRef = useRef(false);
  const isNainaSleepingRef = useRef(false);
  const incomingCallRingingRef = useRef(false);
  const startVoiceListeningRef = useRef<(delayMs?: number) => void>(() => {});
  const handleCommandTextRef = useRef<(rawText: string) => Promise<void>>(async () => {});
  const speakResponseRef = useRef<
    (text: string, language: AssistantLanguage, options?: { continueHandsFree?: boolean }) => void
  >(() => {});
  const speechControllerRef = useRef<WebSpeechController | null>(null);
  const wakeListenerRef = useRef<WebWakeWordListener | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  if (!speechControllerRef.current) {
    speechControllerRef.current = new WebSpeechController();
  }
  if (!wakeListenerRef.current) {
    wakeListenerRef.current = new WebWakeWordListener();
  }

  // Theme resolution (System / Light / Dark)
  useEffect(() => {
    const media = window.matchMedia('(prefers-color-scheme: dark)');
    const applyTheme = () => {
      const dark =
        settings.darkModeOverride !== null ? settings.darkModeOverride : media.matches;
      document.documentElement.setAttribute('data-theme', dark ? 'dark' : 'light');
    };
    applyTheme();
    media.addEventListener('change', applyTheme);
    return () => media.removeEventListener('change', applyTheme);
  }, [settings.darkModeOverride]);

  // Network monitoring
  useEffect(() => {
    const syncNetwork = () => {
      setNetworkState(readBrowserNetworkState(simulatedOffline));
    };
    syncNetwork();
    window.addEventListener('online', syncNetwork);
    window.addEventListener('offline', syncNetwork);
    return () => {
      window.removeEventListener('online', syncNetwork);
      window.removeEventListener('offline', syncNetwork);
    };
  }, [simulatedOffline]);

  // Cleanup speech on unmount
  useEffect(() => {
    return () => {
      speechControllerRef.current?.cancel();
      wakeListenerRef.current?.stop();
      TextToSpeechManager.stop();
    };
  }, []);

  const appendHistory = useCallback(
    (entry: Omit<VoiceHistoryItem, 'id' | 'timestampMillis'>) => {
      const item: VoiceHistoryItem = {
        ...entry,
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        timestampMillis: Date.now(),
      };
      setHistory((prev) => {
        const next = [item, ...prev].slice(0, 50);
        HistoryRepository.save(next);
        return next;
      });
    },
    []
  );

  const speakResponse = useCallback(
    (
      text: string,
      language: AssistantLanguage,
      options?: { continueHandsFree?: boolean }
    ) => {
      const shouldContinue =
        options?.continueHandsFree ?? handsFreeSessionRef.current;

      const scheduleFollowUpIfActive = () => {
        if (
          shouldContinue &&
          handsFreeSessionRef.current &&
          !isNainaSleepingRef.current &&
          permissions.recordAudioGranted
        ) {
          window.setTimeout(() => {
            if (handsFreeSessionRef.current && !isNainaSleepingRef.current) {
              startVoiceListeningRef.current();
            }
          }, 220);
        }
      };

      if (!settings.autoSpeakResponses || !TextToSpeechManager.isSupported()) {
        scheduleFollowUpIfActive();
        return;
      }

      TextToSpeechManager.speak(
        text,
        language,
        () => setStatus({ type: 'Speaking', text }),
        () => {
          setStatus((cur) => (cur.type === 'Speaking' ? { type: 'Idle' } : cur));
          scheduleFollowUpIfActive();
        }
      );
    },
    [permissions.recordAudioGranted, settings.autoSpeakResponses]
  );

  useEffect(() => {
    speakResponseRef.current = speakResponse;
  }, [speakResponse]);

  const applyExecutionResult = useCallback(
    (
      queryText: string,
      language: AssistantLanguage,
      result: CommandExecutionResult
    ) => {
      switch (result.type) {
        case 'SpokenResponse': {
          appendHistory({
            query: queryText,
            response: result.message,
            isOffline: result.isOffline,
            isError: false,
            actionUrl: result.actionUrl,
            actionLabel: result.actionLabel,
          });
          setLastResponseText(result.message);
          setLastActionUrl(result.actionUrl);
          setLastActionLabel(result.actionLabel);
          setStatus(
            settings.autoSpeakResponses && TextToSpeechManager.isSupported()
              ? { type: 'Speaking', text: result.message }
              : { type: 'Idle' }
          );
          speakResponse(result.message, language);

          if (result.inAppAction === 'SETTINGS') {
            setRoute('settings');
          } else if (result.inAppAction === 'CAMERA') {
            setCameraOpen(true);
          } else if (result.inAppAction === 'FILES') {
            fileInputRef.current?.click();
          }
          break;
        }

        case 'NeedsContactSelection': {
          setStatus({ type: 'Idle' });
          const voiceList = result.matches
            .slice(0, 3)
            .map((m, i) => `${i + 1} ${m.displayName}`)
            .join(', ');
          const voicePrompt = `${result.promptMessage} ${voiceList}`;
          setLastResponseText(voicePrompt);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          setContactSelection({ query: result.query, matches: result.matches });
          handsFreeSessionRef.current = permissions.recordAudioGranted;
          setIsHandsFreeActive(permissions.recordAudioGranted);
          speakResponse(voicePrompt, language, { continueHandsFree: true });
          break;
        }

        case 'NeedsCallConfirmation': {
          setStatus({ type: 'Idle' });
          const confirmVoicePrompt = `${result.promptMessage} ${pick(
            language,
            'Yes or No?',
            'हाँ या ना?'
          )}`;
          setLastResponseText(confirmVoicePrompt);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          setContactSelection(null);
          setPendingCallRequest(result.request);
          handsFreeSessionRef.current = permissions.recordAudioGranted;
          setIsHandsFreeActive(permissions.recordAudioGranted);
          speakResponse(confirmVoicePrompt, language, { continueHandsFree: true });
          break;
        }

        case 'NeedsPermission': {
          if (result.permission === 'READ_CONTACTS') {
            lastPendingCallQueryRef.current = queryText;
          }
          setStatus({ type: 'Error', message: result.reason });
          setLastResponseText(result.reason);
          setActivePermissionPrompt(
            buildPermissionPrompt(result.permission, language, result.reason)
          );
          break;
        }

        case 'OfflineUnsupported': {
          appendHistory({
            query: queryText,
            response: result.message,
            isOffline: true,
            isError: true,
          });
          setStatus({ type: 'Error', message: result.message });
          setLastResponseText(result.message);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          speakResponse(result.message, language);
          break;
        }

        case 'Failure': {
          appendHistory({
            query: queryText,
            response: result.message,
            isOffline: result.isOffline,
            isError: true,
          });
          setStatus({ type: 'Error', message: result.message });
          setLastResponseText(result.message);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          speakResponse(result.message, language);
          break;
        }
      }
    },
    [appendHistory, permissions.recordAudioGranted, settings.autoSpeakResponses, speakResponse]
  );

  const handleConfirmCall = useCallback(
    (forceDialerFallback: boolean) => {
      if (!pendingCallRequest) return;
      const useDirectCall =
        !forceDialerFallback && settings.preferDirectCall && permissions.callPhoneGranted;
      const telUri = OfflineCommandRepository.buildTelUri(pendingCallRequest.phoneNumber);
      const targetLabel =
        pendingCallRequest.displayName ?? pendingCallRequest.phoneNumber;
      const language = settings.preferredLanguage;

      const spoken = useDirectCall
        ? pick(language, `Calling ${targetLabel}.`, `${targetLabel} को कॉल कर रही हूँ।`)
        : pick(language, 'Opening dialer.', 'डायलर खोल रही हूँ।');

      appendHistory({
        query: `Call ${targetLabel}`,
        response: spoken,
        isOffline: true,
        isError: false,
        actionUrl: telUri,
        actionLabel: pick(
          language,
          `Dial ${pendingCallRequest.phoneNumber}`,
          `${pendingCallRequest.phoneNumber} डायल करें`
        ),
      });

      handsFreeSessionRef.current = false;
      wakeChimePlayedRef.current = false;
      setIsHandsFreeActive(false);
      setPendingCallRequest(null);
      setLastResponseText(spoken);
      setLastActionUrl(telUri);
      setLastActionLabel(
        pick(
          language,
          `Dial ${pendingCallRequest.phoneNumber}`,
          `${pendingCallRequest.phoneNumber} डायल करें`
        )
      );
      setStatus({ type: 'Idle' });
      speakResponse(spoken, language, { continueHandsFree: false });
    },
    [
      appendHistory,
      pendingCallRequest,
      permissions.callPhoneGranted,
      settings.preferDirectCall,
      settings.preferredLanguage,
      speakResponse,
    ]
  );

  const handleAnswerIncomingCall = useCallback(() => {
    const language = settings.preferredLanguage;
    const res = OfflineCommandRepository.answerIncomingCall(
      language,
      permissions.answerPhoneCallsGranted
    );
    if (res.type !== 'NeedsPermission') {
      incomingCallRingingRef.current = false;
      setIncomingCallRinging(false);
      handsFreeSessionRef.current = false;
      wakeChimePlayedRef.current = false;
      setIsHandsFreeActive(false);
    }
    applyExecutionResult('Answer call', language, res);
  }, [applyExecutionResult, permissions.answerPhoneCallsGranted, settings.preferredLanguage]);

  const handleRejectIncomingCall = useCallback(() => {
    const language = settings.preferredLanguage;
    const res = OfflineCommandRepository.rejectIncomingCall(
      language,
      permissions.answerPhoneCallsGranted
    );
    if (res.type !== 'NeedsPermission') {
      incomingCallRingingRef.current = false;
      setIncomingCallRinging(false);
      handsFreeSessionRef.current = false;
      wakeChimePlayedRef.current = false;
      setIsHandsFreeActive(false);
    }
    applyExecutionResult('Reject call', language, res);
  }, [applyExecutionResult, permissions.answerPhoneCallsGranted, settings.preferredLanguage]);

  const handleSimulateIncomingCall = useCallback(() => {
    const language = settings.preferredLanguage;
    if (!permissions.readPhoneStateGranted) {
      setActivePermissionPrompt(
        buildPermissionPrompt('READ_PHONE_STATE', language)
      );
      return;
    }
    isNainaSleepingRef.current = false;
    setIsNainaSleeping(false);
    incomingCallRingingRef.current = true;
    setIncomingCallRinging(true);
    playMicActivationChime();
    wakeChimePlayedRef.current = true;
    handsFreeSessionRef.current = permissions.recordAudioGranted;
    setIsHandsFreeActive(permissions.recordAudioGranted);
    const prompt = pick(language, 'Incoming call. Pick up?', 'कॉल आ रही है। उठाऊँ?');
    setLastResponseText(prompt);
    setStatus({ type: 'Idle' });
    speakResponse(prompt, language, {
      continueHandsFree: permissions.recordAudioGranted,
    });
  }, [permissions.readPhoneStateGranted, permissions.recordAudioGranted, settings.preferredLanguage, speakResponse]);

  const handleCommandText = useCallback(
    async (rawText: string) => {
      const clean = rawText.trim();
      if (!clean) return;

      const language = settings.preferredLanguage;

      // Voice Sleep / Off command ("Hey Naina band ho ja", "band ho ja", "sleep")
      if (CommandProcessor.isNainaOffCommand(clean)) {
        isNainaSleepingRef.current = true;
        setIsNainaSleeping(true);
        handsFreeSessionRef.current = false;
        wakeChimePlayedRef.current = false;
        setIsHandsFreeActive(false);
        setPendingCallRequest(null);
        setContactSelection(null);
        TextToSpeechManager.stop();
        const msg = pick(language, 'Paused.', 'बंद हो गई।');
        setLastResponseText(msg);
        setStatus({ type: 'Idle' });
        speakResponse(msg, language, { continueHandsFree: false });
        return;
      }

      // Voice Wake / On command ("Hey Naina on ho ja", "on ho ja", "chalu ho ja")
      if (CommandProcessor.isNainaOnCommand(clean)) {
        const wasSleeping = isNainaSleepingRef.current;
        isNainaSleepingRef.current = false;
        setIsNainaSleeping(false);
        handsFreeSessionRef.current = permissions.recordAudioGranted;
        setIsHandsFreeActive(permissions.recordAudioGranted);
        if (!wakeChimePlayedRef.current) {
          playMicActivationChime();
          wakeChimePlayedRef.current = true;
        }
        const msg = wasSleeping
          ? pick(language, "I'm on.", 'ऑन हो गई।')
          : pick(language, 'Already on.', 'पहले से ऑन हूँ।');
        setLastResponseText(msg);
        setStatus({ type: 'Idle' });
        speakResponse(msg, language, {
          continueHandsFree: permissions.recordAudioGranted,
        });
        return;
      }

      // If sleeping, ignore non-wake commands until woken up with "Hey Naina"
      const wakeCheck = WakeWordDetector.detect(clean);
      if (isNainaSleepingRef.current && !wakeCheck.matched) {
        return;
      }
      if (isNainaSleepingRef.current && wakeCheck.matched) {
        isNainaSleepingRef.current = false;
        setIsNainaSleeping(false);
        if (!wakeChimePlayedRef.current) {
          playMicActivationChime();
          wakeChimePlayedRef.current = true;
        }
      }

      // Mid-action interruption ("nahi nahi", "नहीं नहीं", "no no", "ruko", "cancel")
      const interrupt = CommandProcessor.parseInterruptCommand(clean);
      if (interrupt.interrupted) {
        TextToSpeechManager.stop();
        setPendingCallRequest(null);
        setContactSelection(null);
        if (interrupt.trailingCommand) {
          void handleCommandText(interrupt.trailingCommand);
          return;
        }
        const isHindiSpeech =
          language === 'HINDI' ||
          /[\u0900-\u097F]/.test(clean) ||
          /\b(?:nahi|ruko|mat|are|chhodo|rehne)\b/i.test(clean);
        const askText = isHindiSpeech
          ? 'क्या हुआ यार, क्या करूँ?'
          : 'What happened, buddy? What should I do?';
        const askLang: AssistantLanguage = isHindiSpeech ? 'HINDI' : 'ENGLISH';
        setLastResponseText(askText);
        setStatus({ type: 'Idle' });
        handsFreeSessionRef.current = permissions.recordAudioGranted;
        setIsHandsFreeActive(permissions.recordAudioGranted);
        speakResponse(askText, askLang, {
          continueHandsFree: permissions.recordAudioGranted,
        });
        return;
      }

      // Hands-free incoming call voice pickup/reject
      if (incomingCallRingingRef.current) {
        const callDecision = CommandProcessor.parseIncomingCallDecision(clean);
        if (callDecision === 'ANSWER') {
          handleAnswerIncomingCall();
          return;
        }
        if (callDecision === 'REJECT') {
          handleRejectIncomingCall();
          return;
        }
      }

      // Hands-free voice confirmation for pending call dialog
      if (pendingCallRequest) {
        const decision = CommandProcessor.parseVoiceConfirmation(clean);
        if (decision === 'YES') {
          handleConfirmCall(false);
          return;
        }
        if (decision === 'NO') {
          setPendingCallRequest(null);
          const cancelled = pick(
            language,
            'Cancelled. What next?',
            'रद्द। क्या हुआ यार, क्या करूँ?'
          );
          setLastResponseText(cancelled);
          setStatus({ type: 'Idle' });
          speakResponse(cancelled, language);
          return;
        }
      }

      // Hands-free voice choice for multiple contacts
      if (contactSelection) {
        const chosen = CommandProcessor.parseContactSelectionChoice(
          clean,
          contactSelection.matches
        );
        if (chosen && chosen.phoneNumbers[0]) {
          const phone = chosen.phoneNumbers[0].number;
          const prompt = pick(
            language,
            `Call ${chosen.displayName}? Yes or No?`,
            `${chosen.displayName} को कॉल करूँ? हाँ या ना?`
          );
          setContactSelection(null);
          setPendingCallRequest({
            displayName: chosen.displayName,
            phoneNumber: phone,
            hasCallPermission: permissions.callPhoneGranted,
          });
          setLastResponseText(prompt);
          handsFreeSessionRef.current = permissions.recordAudioGranted;
          setIsHandsFreeActive(permissions.recordAudioGranted);
          speakResponse(prompt, language, { continueHandsFree: true });
          return;
        }
      }

      if (CommandProcessor.isStopSessionCommand(clean)) {
        handsFreeSessionRef.current = false;
        wakeChimePlayedRef.current = false;
        setIsHandsFreeActive(false);
        const bye = pick(language, 'Okay.', 'ठीक है।');
        setLastResponseText(bye);
        setStatus({ type: 'Idle' });
        speakResponse(bye, language, { continueHandsFree: false });
        return;
      }

      if (wakeCheck.matched && !wakeCheck.trailingCommand) {
        handsFreeSessionRef.current = permissions.recordAudioGranted;
        setIsHandsFreeActive(permissions.recordAudioGranted);
        if (!wakeChimePlayedRef.current) {
          playMicActivationChime();
          wakeChimePlayedRef.current = true;
        }
        if (permissions.recordAudioGranted) {
          startVoiceListeningRef.current(280);
        } else {
          const ack = pick(language, 'Listening.', 'हाँ, बोलो।');
          setLastResponseText(ack);
          speakResponse(ack, language, { continueHandsFree: false });
        }
        return;
      }

      setStatus({ type: 'Processing' });
      const { command, result } = await executeCommand({
        rawText: clean,
        preferredLanguage: settings.preferredLanguage,
        aiBackendUrl: settings.aiBackendUrl,
        networkState,
        permissions,
      });
      applyExecutionResult(clean, command.language, result);
    },
    [
      applyExecutionResult,
      contactSelection,
      handleAnswerIncomingCall,
      handleConfirmCall,
      handleRejectIncomingCall,
      networkState,
      pendingCallRequest,
      permissions,
      settings.aiBackendUrl,
      settings.preferredLanguage,
      speakResponse,
    ]
  );

  useEffect(() => {
    handleCommandTextRef.current = handleCommandText;
  }, [handleCommandText]);

  const startVoiceListening = useCallback(
    (delayMs = 0) => {
      wakeListenerRef.current?.stop(setIsWakeListeningActive);
      TextToSpeechManager.stop();
      setLastActionUrl(undefined);
      setLastActionLabel(undefined);
      setStatus({ type: 'Listening', rmsDb: 0, partialText: '' });

      void speechControllerRef.current?.start(
        settings.preferredLanguage,
        {
          onReady: () => {
            setStatus({ type: 'Listening', rmsDb: 0, partialText: '' });
          },
          onRms: (rmsDb) => {
            setStatus((cur) =>
              cur.type === 'Listening' ? { ...cur, rmsDb } : cur
            );
          },
          onPartial: (partialText) => {
            setStatus((cur) =>
              cur.type === 'Listening' ? { ...cur, partialText } : cur
            );
          },
          onFinal: (finalText) => {
            void handleCommandTextRef.current(finalText);
          },
          onError: (message) => {
            if (handsFreeSessionRef.current) {
              handsFreeSessionRef.current = false;
              wakeChimePlayedRef.current = false;
              setIsHandsFreeActive(false);
              setStatus({ type: 'Idle' });
            } else {
              setStatus({ type: 'Error', message });
              setLastResponseText(message);
            }
          },
          onEnd: () => {
            if (handsFreeSessionRef.current) {
              handsFreeSessionRef.current = false;
              wakeChimePlayedRef.current = false;
              setIsHandsFreeActive(false);
            }
            setStatus((cur) => (cur.type === 'Listening' ? { type: 'Idle' } : cur));
          },
        },
        delayMs
      );
    },
    [settings.preferredLanguage]
  );

  useEffect(() => {
    startVoiceListeningRef.current = startVoiceListening;
  }, [startVoiceListening]);

  const isAudioBusy =
    status.type === 'Listening' ||
    status.type === 'Processing' ||
    status.type === 'Speaking';
  const canWakeListen =
    settings.wakeWordEnabled &&
    permissions.recordAudioGranted &&
    !isHandsFreeActive &&
    !isAudioBusy;

  // Continuous "Hey Naina" wake word listener (offline & online)
  useEffect(() => {
    const wakeListener = wakeListenerRef.current;
    if (!wakeListener) return;

    if (!canWakeListen) {
      wakeListener.stop(setIsWakeListeningActive);
      return;
    }

    wakeListener.start(
      settings.preferredLanguage,
      (trailingCommand) => {
        const cleanTrailing = trailingCommand.trim();
        if (isNainaSleepingRef.current) {
          if (cleanTrailing && CommandProcessor.isNainaOffCommand(cleanTrailing)) {
            return;
          }
          isNainaSleepingRef.current = false;
          setIsNainaSleeping(false);
          handsFreeSessionRef.current = true;
          setIsHandsFreeActive(true);
          if (!wakeChimePlayedRef.current) {
            playMicActivationChime();
            wakeChimePlayedRef.current = true;
          }
          if (!cleanTrailing || CommandProcessor.isNainaOnCommand(cleanTrailing)) {
            const msg = pick(settings.preferredLanguage, "I'm on.", 'ऑन हो गई।');
            setLastResponseText(msg);
            speakResponseRef.current(msg, settings.preferredLanguage, {
              continueHandsFree: true,
            });
          } else {
            void handleCommandTextRef.current(cleanTrailing);
          }
          return;
        }

        if (cleanTrailing && CommandProcessor.isNainaOffCommand(cleanTrailing)) {
          void handleCommandTextRef.current(cleanTrailing);
          return;
        }

        handsFreeSessionRef.current = true;
        setIsHandsFreeActive(true);
        if (!wakeChimePlayedRef.current) {
          playMicActivationChime();
          wakeChimePlayedRef.current = true;
        }

        if (cleanTrailing) {
          void handleCommandTextRef.current(cleanTrailing);
        } else {
          startVoiceListeningRef.current(280);
        }
      },
      setIsWakeListeningActive
    );

    return () => {
      wakeListener.stop(setIsWakeListeningActive);
    };
  }, [canWakeListen, settings.preferredLanguage]);

  const handleMicClick = () => {
    if (status.type === 'Listening') {
      handsFreeSessionRef.current = false;
      wakeChimePlayedRef.current = false;
      setIsHandsFreeActive(false);
      speechControllerRef.current?.stop();
      return;
    }

    if (!permissions.recordAudioGranted) {
      setActivePermissionPrompt(
        buildPermissionPrompt('RECORD_AUDIO', settings.preferredLanguage)
      );
      return;
    }

    isNainaSleepingRef.current = false;
    setIsNainaSleeping(false);
    handsFreeSessionRef.current = true;
    setIsHandsFreeActive(true);
    if (!wakeChimePlayedRef.current) {
      playMicActivationChime();
      wakeChimePlayedRef.current = true;
      startVoiceListening(280);
    } else {
      startVoiceListening();
    }
  };

  const handleStopSpeaking = () => {
    handsFreeSessionRef.current = false;
    wakeChimePlayedRef.current = false;
    setIsHandsFreeActive(false);
    speechControllerRef.current?.cancel();
    TextToSpeechManager.stop();
    setStatus({ type: 'Idle' });
  };

  const handleProceedPermission = async () => {
    const prompt = activePermissionPrompt;
    if (!prompt) return;
    setActivePermissionPrompt(null);

    let granted = true;
    if (prompt.permission === 'RECORD_AUDIO') {
      granted = (await speechControllerRef.current?.requestMicPermission()) ?? false;
    }

    const updated: PermissionStatusSnapshot = {
      ...permissions,
      recordAudioGranted:
        prompt.permission === 'RECORD_AUDIO' ? granted : permissions.recordAudioGranted,
      readContactsGranted:
        prompt.permission === 'READ_CONTACTS' ? granted : permissions.readContactsGranted,
      callPhoneGranted:
        prompt.permission === 'CALL_PHONE' ? granted : permissions.callPhoneGranted,
      readPhoneStateGranted:
        prompt.permission === 'READ_PHONE_STATE' ? granted : permissions.readPhoneStateGranted,
      answerPhoneCallsGranted:
        prompt.permission === 'ANSWER_PHONE_CALLS' ? granted : permissions.answerPhoneCallsGranted,
    };
    setPermissions(updated);
    PermissionRepository.save(updated);

    if (!granted) {
      setActivePermissionPrompt(
        buildPermissionPrompt(
          prompt.permission,
          settings.preferredLanguage,
          pick(
            settings.preferredLanguage,
            'Microphone permission was denied in the browser. You can enable it in site settings or type commands below.',
            'ब्राउज़र में माइक्रोफ़ोन अनुमति अस्वीकार की गई। आप साइट सेटिंग्स में अनुमति दें या नीचे कमांड लिखें।'
          ),
          true
        )
      );
      return;
    }

    if (prompt.permission === 'RECORD_AUDIO') {
      wakeListenerRef.current?.resetPermissionBlock();
      startVoiceListening();
    } else if (prompt.permission === 'CALL_PHONE') {
      setPendingCallRequest((cur) => (cur ? { ...cur, hasCallPermission: true } : cur));
    } else if (prompt.permission === 'ANSWER_PHONE_CALLS') {
      if (incomingCallRingingRef.current) {
        incomingCallRingingRef.current = false;
        setIncomingCallRinging(false);
        const res = OfflineCommandRepository.answerIncomingCall(settings.preferredLanguage, true);
        applyExecutionResult('Answer call', settings.preferredLanguage, res);
      }
    } else if (prompt.permission === 'READ_CONTACTS') {
      const retry = lastPendingCallQueryRef.current;
      lastPendingCallQueryRef.current = null;
      if (retry) {
        void handleCommandText(retry);
      }
    }
  };

  const updateSettings = (updater: (prev: AssistantSettings) => AssistantSettings) => {
    setSettings((prev) => {
      const next = updater(prev);
      SettingsRepository.save(next);
      return next;
    });
  };

  return (
    <>
      <input
        ref={fileInputRef}
        type="file"
        className="hidden"
        aria-hidden="true"
        onChange={() => {
          // Local browser file picker triggered by "Open files"
        }}
      />

      {route === 'settings' ? (
        <SettingsScreen
          settings={settings}
          permissions={permissions}
          securityAssessment={securityAssessment}
          saveFeedback={saveFeedback}
          contacts={contacts}
          onBack={() => setRoute('main')}
          onLanguageSelected={(lang) =>
            updateSettings((prev) => ({ ...prev, preferredLanguage: lang }))
          }
          onSaveBackendUrl={(url) => {
            const normalized = InputSanitizer.normalizeBackendUrlInput(url);
            if (normalized && !InputSanitizer.validateHttpsUrl(normalized)) {
              setSaveFeedback('InvalidHttpsUrl');
              return;
            }
            const ok = SecureStorageRepository.setAiBackendUrl(url);
            if (ok) {
              updateSettings((prev) => ({
                ...prev,
                aiBackendUrl: SecureStorageRepository.getAiBackendUrl(),
              }));
              setSaveFeedback('UrlSaved');
            } else {
              setSaveFeedback('StorageUnavailable');
            }
          }}
          onSaveAuthToken={(token) => {
            const ok = SecureStorageRepository.setAiAuthToken(token);
            if (ok) {
              updateSettings((prev) => ({ ...prev, hasAuthToken: true }));
              setSaveFeedback('TokenSaved');
            } else {
              setSaveFeedback('StorageUnavailable');
            }
          }}
          onClearSecureSecrets={() => {
            SecureStorageRepository.clearSecrets();
            updateSettings((prev) => ({
              ...prev,
              aiBackendUrl: '',
              hasAuthToken: false,
            }));
            setSaveFeedback('SecretsCleared');
          }}
          onClearFeedback={() => setSaveFeedback('Idle')}
          onAutoSpeakChanged={(enabled) =>
            updateSettings((prev) => ({ ...prev, autoSpeakResponses: enabled }))
          }
          onPreferDirectCallChanged={(enabled) =>
            updateSettings((prev) => ({ ...prev, preferDirectCall: enabled }))
          }
          onWakeWordChanged={(enabled) => {
            if (enabled && !permissions.recordAudioGranted) {
              setActivePermissionPrompt(
                buildPermissionPrompt('RECORD_AUDIO', settings.preferredLanguage)
              );
            }
            wakeListenerRef.current?.resetPermissionBlock();
            updateSettings((prev) => ({ ...prev, wakeWordEnabled: enabled }));
          }}
          onThemeModeChanged={(darkMode) =>
            updateSettings((prev) => ({ ...prev, darkModeOverride: darkMode }))
          }
          onRequestPermission={(perm) =>
            setActivePermissionPrompt(
              buildPermissionPrompt(perm, settings.preferredLanguage)
            )
          }
          onTogglePermission={(perm, granted) => {
            const next: PermissionStatusSnapshot = {
              ...permissions,
              recordAudioGranted:
                perm === 'RECORD_AUDIO' ? granted : permissions.recordAudioGranted,
              readContactsGranted:
                perm === 'READ_CONTACTS' ? granted : permissions.readContactsGranted,
              callPhoneGranted:
                perm === 'CALL_PHONE' ? granted : permissions.callPhoneGranted,
              readPhoneStateGranted:
                perm === 'READ_PHONE_STATE' ? granted : permissions.readPhoneStateGranted,
              answerPhoneCallsGranted:
                perm === 'ANSWER_PHONE_CALLS' ? granted : permissions.answerPhoneCallsGranted,
            };
            setPermissions(next);
            PermissionRepository.save(next);
          }}
          onAddContact={(name, phone) => {
            setContacts(ContactRepository.addContact(name, phone));
          }}
          onDeleteContact={(id) => {
            setContacts(ContactRepository.deleteContact(id));
          }}
          onClearHistory={() => {
            HistoryRepository.clear();
            setHistory([]);
          }}
        />
      ) : (
        <MainScreen
          status={status}
          networkState={networkState}
          settings={settings}
          history={history}
          lastResponseText={lastResponseText}
          lastActionUrl={lastActionUrl}
          lastActionLabel={lastActionLabel}
          securityAssessment={securityAssessment}
          permissions={permissions}
          activePermissionPrompt={activePermissionPrompt}
          contactSelection={contactSelection}
          pendingCallRequest={pendingCallRequest}
          cameraOpen={cameraOpen}
          onMicClick={handleMicClick}
          onStopClick={handleStopSpeaking}
          onToggleLanguage={() =>
            updateSettings((prev) => ({
              ...prev,
              preferredLanguage:
                prev.preferredLanguage === 'ENGLISH' ? 'HINDI' : 'ENGLISH',
            }))
          }
          onToggleSimulatedOffline={() => setSimulatedOffline((v) => !v)}
          onOpenSettings={() => setRoute('settings')}
          onSubmitCommand={(text) => {
            void handleCommandText(text);
          }}
          onClearHistory={() => {
            HistoryRepository.clear();
            setHistory([]);
          }}
          onClearError={() =>
            setStatus((cur) => (cur.type === 'Error' ? { type: 'Idle' } : cur))
          }
          onContactSelected={(displayName, phoneNumber) => {
            const prompt = pick(
              settings.preferredLanguage,
              `Call ${displayName} at ${phoneNumber}?`,
              `क्या ${displayName} को ${phoneNumber} पर कॉल करें?`
            );
            setContactSelection(null);
            setPendingCallRequest({
              displayName,
              phoneNumber,
              hasCallPermission: permissions.callPhoneGranted,
            });
            setLastResponseText(prompt);
          }}
          onDismissContactSheet={() => {
            setContactSelection(null);
            setStatus({ type: 'Idle' });
          }}
          onConfirmDirectCall={() => handleConfirmCall(false)}
          onOpenDialerFallback={() => handleConfirmCall(true)}
          onRequestCallPermission={() =>
            setActivePermissionPrompt(
              buildPermissionPrompt(
                'CALL_PHONE',
                settings.preferredLanguage,
                pick(
                  settings.preferredLanguage,
                  'Grant Phone Call permission to place the call directly, or use Open Dialer without extra permission.',
                  'सीधे कॉल करने के लिए फ़ोन कॉल अनुमति दें, या बिना अनुमति के डायलर खोलें।'
                )
              )
            )
          }
          onDismissCallDialog={() => {
            setPendingCallRequest(null);
            setStatus({ type: 'Idle' });
          }}
          onProceedPermission={() => {
            void handleProceedPermission();
          }}
          onOpenAppSettingsFromPrompt={() => {
            setActivePermissionPrompt(null);
            setRoute('settings');
          }}
          onDismissPermissionDialog={() => setActivePermissionPrompt(null)}
          onDismissCamera={() => setCameraOpen(false)}
          isWakeListeningActive={isWakeListeningActive}
          isNainaSleeping={isNainaSleeping}
          incomingCallRinging={incomingCallRinging}
          onSimulateIncomingCall={handleSimulateIncomingCall}
          onAnswerIncomingCall={handleAnswerIncomingCall}
          onRejectIncomingCall={handleRejectIncomingCall}
          onToggleWakeWord={() => {
            if (!permissions.recordAudioGranted) {
              setActivePermissionPrompt(
                buildPermissionPrompt('RECORD_AUDIO', settings.preferredLanguage)
              );
              return;
            }
            if (isNainaSleepingRef.current) {
              isNainaSleepingRef.current = false;
              setIsNainaSleeping(false);
              handsFreeSessionRef.current = false;
              setIsHandsFreeActive(false);
              wakeListenerRef.current?.resetPermissionBlock();
              playMicActivationChime();
              return;
            }
            const nextEnabled = !settings.wakeWordEnabled;
            wakeListenerRef.current?.resetPermissionBlock();
            if (nextEnabled) {
              handsFreeSessionRef.current = false;
              setIsHandsFreeActive(false);
              wakeChimePlayedRef.current = false;
              playMicActivationChime();
            }
            updateSettings((prev) => ({
              ...prev,
              wakeWordEnabled: nextEnabled,
            }));
          }}
        />
      )}
    </>
  );
}

export default App;
