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
} from './data/speechManagers';
import { pick } from './utils/bilingualTextProvider';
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
  const [securityAssessment] = useState(() => DeviceSecurityChecker.assess());

  const lastPendingCallQueryRef = useRef<string | null>(null);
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
    (text: string, language: AssistantLanguage) => {
      if (!settings.autoSpeakResponses || !TextToSpeechManager.isSupported()) {
        return;
      }
      TextToSpeechManager.speak(
        text,
        language,
        () => setStatus({ type: 'Speaking', text }),
        () =>
          setStatus((cur) => (cur.type === 'Speaking' ? { type: 'Idle' } : cur))
      );
    },
    [settings.autoSpeakResponses]
  );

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
          setLastResponseText(result.promptMessage);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          setContactSelection({ query: result.query, matches: result.matches });
          speakResponse(result.promptMessage, language);
          break;
        }

        case 'NeedsCallConfirmation': {
          setStatus({ type: 'Idle' });
          setLastResponseText(result.promptMessage);
          setLastActionUrl(undefined);
          setLastActionLabel(undefined);
          setContactSelection(null);
          setPendingCallRequest(result.request);
          speakResponse(result.promptMessage, language);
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
    [appendHistory, settings.autoSpeakResponses, speakResponse]
  );

  const handleCommandText = useCallback(
    async (rawText: string) => {
      const clean = rawText.trim();
      if (!clean) return;

      const wakeCheck = WakeWordDetector.detect(clean);
      if (wakeCheck.matched && !wakeCheck.trailingCommand) {
        const ack = pick(
          settings.preferredLanguage,
          "Yes, I'm listening. Speak your command.",
          'हाँ, मैं सुन रही हूँ। अपना कमांड बोलें।'
        );
        setLastResponseText(ack);
        speakResponse(ack, settings.preferredLanguage);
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
      networkState,
      permissions,
      settings.aiBackendUrl,
      settings.preferredLanguage,
      speakResponse,
    ]
  );

  const startVoiceListening = useCallback(() => {
    wakeListenerRef.current?.stop(setIsWakeListeningActive);
    TextToSpeechManager.stop();
    setContactSelection(null);
    setPendingCallRequest(null);
    setLastActionUrl(undefined);
    setLastActionLabel(undefined);
    setStatus({ type: 'Listening', rmsDb: 0, partialText: '' });

    void speechControllerRef.current?.start(settings.preferredLanguage, {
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
        void handleCommandText(finalText);
      },
      onError: (message) => {
        setStatus({ type: 'Error', message });
        setLastResponseText(message);
      },
      onEnd: () => {
        setStatus((cur) => (cur.type === 'Listening' ? { type: 'Idle' } : cur));
      },
    });
  }, [handleCommandText, settings.preferredLanguage]);

  // Continuous "Hey Naina" wake word listener (offline & online)
  useEffect(() => {
    const wakeListener = wakeListenerRef.current;
    if (!wakeListener) return;

    const shouldRun =
      settings.wakeWordEnabled &&
      permissions.recordAudioGranted &&
      status.type !== 'Listening' &&
      status.type !== 'Processing' &&
      status.type !== 'Speaking';

    if (!shouldRun) {
      wakeListener.stop(setIsWakeListeningActive);
      return;
    }

    wakeListener.start(
      settings.preferredLanguage,
      (trailingCommand) => {
        if (trailingCommand.trim()) {
          void handleCommandText(trailingCommand);
        } else {
          window.setTimeout(() => {
            startVoiceListening();
          }, 180);
        }
      },
      setIsWakeListeningActive
    );

    return () => {
      wakeListener.stop(setIsWakeListeningActive);
    };
  }, [
    handleCommandText,
    permissions.recordAudioGranted,
    settings.preferredLanguage,
    settings.wakeWordEnabled,
    startVoiceListening,
    status.type,
  ]);

  const handleMicClick = () => {
    if (status.type === 'Listening') {
      speechControllerRef.current?.stop();
      return;
    }

    if (!permissions.recordAudioGranted) {
      setActivePermissionPrompt(
        buildPermissionPrompt('RECORD_AUDIO', settings.preferredLanguage)
      );
      return;
    }

    startVoiceListening();
  };

  const handleStopSpeaking = () => {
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
    } else if (prompt.permission === 'READ_CONTACTS') {
      const retry = lastPendingCallQueryRef.current;
      lastPendingCallQueryRef.current = null;
      if (retry) {
        void handleCommandText(retry);
      }
    }
  };

  const handleConfirmCall = (forceDialerFallback: boolean) => {
    if (!pendingCallRequest) return;
    const useDirectCall =
      !forceDialerFallback && settings.preferDirectCall && permissions.callPhoneGranted;
    const telUri = OfflineCommandRepository.buildTelUri(pendingCallRequest.phoneNumber);
    const targetLabel =
      pendingCallRequest.displayName ?? pendingCallRequest.phoneNumber;
    const language = settings.preferredLanguage;

    const spoken = useDirectCall
      ? pick(language, `Calling ${targetLabel}.`, `${targetLabel} को कॉल कर रहा हूँ।`)
      : pick(
          language,
          `Opening dialer for ${targetLabel}.`,
          `${targetLabel} के लिए डायलर खोल रहा हूँ।`
        );

    appendHistory({
      query: `Call ${targetLabel}`,
      response: spoken,
      isOffline: true,
      isError: false,
      actionUrl: telUri,
      actionLabel: pick(language, `Dial ${pendingCallRequest.phoneNumber}`, `${pendingCallRequest.phoneNumber} डायल करें`),
    });

    setPendingCallRequest(null);
    setLastResponseText(spoken);
    setLastActionUrl(telUri);
    setLastActionLabel(
      pick(language, `Dial ${pendingCallRequest.phoneNumber}`, `${pendingCallRequest.phoneNumber} डायल करें`)
    );
    setStatus({ type: 'Idle' });
    speakResponse(spoken, language);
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
            const ok = SecureStorageRepository.setAiBackendUrl(url);
            if (ok) {
              updateSettings((prev) => ({
                ...prev,
                aiBackendUrl: SecureStorageRepository.getAiBackendUrl(),
              }));
              setSaveFeedback('UrlSaved');
            } else if (!securityAssessment.isSecureStorageAvailable) {
              setSaveFeedback('StorageUnavailable');
            } else {
              setSaveFeedback('InvalidHttpsUrl');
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
          onToggleWakeWord={() => {
            if (!permissions.recordAudioGranted) {
              setActivePermissionPrompt(
                buildPermissionPrompt('RECORD_AUDIO', settings.preferredLanguage)
              );
              return;
            }
            wakeListenerRef.current?.resetPermissionBlock();
            updateSettings((prev) => ({
              ...prev,
              wakeWordEnabled: !prev.wakeWordEnabled,
            }));
          }}
        />
      )}
    </>
  );
}

export default App;
