import { FormEvent, useState } from 'react';
import {
  AlertCircle,
  AlertTriangle,
  Ear,
  ExternalLink,
  Languages,
  Phone,
  PhoneOff,
  Send,
  Settings,
  Square,
  Trash2,
} from 'lucide-react';
import {
  AssistantLanguage,
  AssistantSettings,
  AssistantStatus,
  ContactMatch,
  NetworkState,
  PendingCallRequest,
  PermissionPromptState,
  PermissionStatusSnapshot,
  PlaceCandidate,
  SecurityAssessment,
  UserCoordinates,
  VoiceHistoryItem,
} from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';
import { InputSanitizer } from '../utils/inputSanitizer';
import { AnimatedMicButton } from '../components/AnimatedMicButton';
import { VoiceWaveform } from '../components/VoiceWaveform';
import { AssistantStatusChip, NetworkStatusBanner } from '../components/NetworkStatusBanner';
import { HistoryCard } from '../components/HistoryCard';
import {
  CallConfirmationDialog,
  CameraPreviewDialog,
  ContactSelectionSheet,
  PermissionRationaleDialog,
  PlaceSelectionSheet,
} from '../components/AssistantDialogs';

interface MainScreenProps {
  status: AssistantStatus;
  networkState: NetworkState;
  settings: AssistantSettings;
  history: VoiceHistoryItem[];
  lastResponseText: string;
  lastActionUrl?: string;
  lastActionLabel?: string;
  securityAssessment: SecurityAssessment;
  permissions: PermissionStatusSnapshot;
  activePermissionPrompt: PermissionPromptState | null;
  contactSelection: { query: string; matches: ContactMatch[] } | null;
  placeSelection: {
    query: string;
    candidates: PlaceCandidate[];
    userCoords: UserCoordinates | null;
  } | null;
  pendingCallRequest: PendingCallRequest | null;
  cameraOpen: boolean;
  onMicClick: () => void;
  onStopClick: () => void;
  onToggleLanguage: () => void;
  onToggleSimulatedOffline: () => void;
  onOpenSettings: () => void;
  onSubmitCommand: (text: string) => void;
  onClearHistory: () => void;
  onClearError: () => void;
  onContactSelected: (displayName: string, phoneNumber: string) => void;
  onDismissContactSheet: () => void;
  onPlaceSelected: (place: PlaceCandidate) => void;
  onDismissPlaceSheet: () => void;
  onConfirmDirectCall: () => void;
  onOpenDialerFallback: () => void;
  onRequestCallPermission: () => void;
  onDismissCallDialog: () => void;
  onProceedPermission: () => void;
  onOpenAppSettingsFromPrompt: () => void;
  onDismissPermissionDialog: () => void;
  onDismissCamera: () => void;
  isWakeListeningActive: boolean;
  isNainaSleeping?: boolean;
  sessionRemainingLabel?: string;
  incomingCallRinging?: boolean;
  onSimulateIncomingCall?: () => void;
  onAnswerIncomingCall?: () => void;
  onRejectIncomingCall?: () => void;
  onStopAssistant?: () => void;
  onToggleWakeWord: () => void;
}

export function MainScreen({
  status,
  networkState,
  settings,
  history,
  lastResponseText,
  lastActionUrl,
  lastActionLabel,
  securityAssessment,
  permissions,
  activePermissionPrompt,
  contactSelection,
  placeSelection,
  pendingCallRequest,
  cameraOpen,
  onMicClick,
  onStopClick,
  onToggleLanguage,
  onToggleSimulatedOffline,
  onOpenSettings,
  onSubmitCommand,
  onClearHistory,
  onClearError,
  onContactSelected,
  onDismissContactSheet,
  onPlaceSelected,
  onDismissPlaceSheet,
  onConfirmDirectCall,
  onOpenDialerFallback,
  onRequestCallPermission,
  onDismissCallDialog,
  onProceedPermission,
  onOpenAppSettingsFromPrompt,
  onDismissPermissionDialog,
  onDismissCamera,
  isWakeListeningActive,
  isNainaSleeping = false,
  sessionRemainingLabel = '',
  incomingCallRinging = false,
  onSimulateIncomingCall,
  onAnswerIncomingCall,
  onRejectIncomingCall,
  onStopAssistant,
  onToggleWakeWord,
}: MainScreenProps) {
  const [commandInput, setCommandInput] = useState('');
  const language: AssistantLanguage = settings.preferredLanguage;
  const safeLastActionUrl = InputSanitizer.sanitizeActionHref(lastActionUrl);

  const quickSuggestions =
    language === 'HINDI'
      ? [
          'रायपुर ले चलो',
          'इंटरनेट चेक करो',
          'कैमरा खोलो',
          'यूट्यूब खोलो',
          'व्हाट्सएप खोलो',
          'सेटिंग्स खोलो',
        ]
      : [
          'Navigate to Raipur',
          'Is internet connected',
          'Open camera',
          'Open YouTube',
          'Open WhatsApp',
          'Open settings',
        ];

  let promptHeadline = '';
  if (status.type === 'Listening') {
    promptHeadline =
      status.partialText.trim() ||
      pick(language, 'Listening… speak now', 'सुन रहा हूँ… अब बोलें');
  } else if (status.type === 'Processing') {
    promptHeadline = pick(language, 'Processing your command…', 'कमांड प्रोसेस हो रहा है…');
  } else if (status.type === 'Speaking') {
    promptHeadline = status.text;
  } else if (status.type === 'Error') {
    promptHeadline = status.message;
  } else {
    promptHeadline =
      lastResponseText.trim() ||
      pick(
        language,
        'Tap the microphone and speak in English or Hindi',
        'माइक्रोफ़ोन दबाएं और हिंदी या अंग्रेज़ी में बोलें'
      );
  }

  const handleFormSubmit = (e: FormEvent) => {
    e.preventDefault();
    const trimmed = commandInput.trim();
    if (!trimmed) return;
    setCommandInput('');
    onSubmitCommand(trimmed);
  };

  return (
    <div
      className="flex min-h-full w-full justify-center"
      style={{ background: 'var(--bg-gradient)' }}
    >
      <div className="flex min-h-full w-full max-w-2xl flex-col px-4 pb-6 pt-3 sm:px-6">
        {/* Top Bar */}
        <header className="flex items-center justify-between gap-3 py-2">
          <div>
            <h1
              className="text-[22px] font-bold leading-tight"
              style={{ color: 'var(--md-on-background)' }}
            >
              Aether Voice
            </h1>
            <div className="mt-1">
              <NetworkStatusBanner
                networkState={networkState}
                language={language}
                onToggleSimulatedOffline={onToggleSimulatedOffline}
              />
            </div>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={onToggleLanguage}
              aria-label="Switch language"
              className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-semibold transition-opacity hover:opacity-85 cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary-container)',
                color: 'var(--md-on-primary-container)',
              }}
            >
              <Languages className="h-4 w-4" />
              <span>{language === 'ENGLISH' ? 'EN' : 'HI'}</span>
            </button>

            <button
              type="button"
              onClick={onOpenSettings}
              aria-label="Settings"
              className="rounded-full p-2 transition-colors hover:bg-black/5 dark:hover:bg-white/10 cursor-pointer"
              style={{ color: 'var(--md-on-background)' }}
            >
              <Settings className="h-6 w-6" />
            </button>
          </div>
        </header>

        {/* Security Banner */}
        {securityAssessment.hasWarnings && (
          <div
            className="mb-2 flex items-center gap-2 rounded-[14px] px-3 py-2 text-xs font-semibold"
            style={{
              backgroundColor: 'color-mix(in srgb, var(--status-offline) 16%, transparent)',
              color: 'var(--status-offline)',
            }}
          >
            <AlertTriangle className="h-4 w-4 shrink-0" />
            <span>
              {securityAssessment.isTamperSuspected
                ? pick(
                    language,
                    'Integrity check warning: Online AI tokens are disabled.',
                    'सुरक्षा चेतावनी: ऑनलाइन AI टोकन अक्षम हैं।'
                  )
                : pick(
                    language,
                    'Security notice: Non-HTTPS context or storage limitation detected.',
                    'सुरक्षा सूचना: असुरक्षित संदर्भ या स्टोरेज सीमा पाई गई।'
                  )}
            </span>
          </div>
        )}

        {/* Incoming Call Banner */}
        {incomingCallRinging && (
          <div
            className="mb-3 rounded-[20px] p-4 shadow-sm"
            style={{
              backgroundColor: 'var(--md-primary-container)',
              color: 'var(--md-on-primary-container)',
            }}
          >
            <div className="text-sm font-bold">
              {pick(
                language,
                'Incoming Call • Naina Active',
                'कॉल आ रही है • नैना सक्रिय'
              )}
            </div>
            <p className="mt-1 text-xs opacity-90">
              {pick(
                language,
                'Say "Pick up" or "Reject"',
                '"उठाओ" या "काट दो" बोलें'
              )}
            </p>
            <div className="mt-3 flex items-center gap-2.5">
              <button
                type="button"
                onClick={onAnswerIncomingCall}
                className="inline-flex items-center gap-1.5 rounded-full px-4 py-1.5 text-xs font-semibold cursor-pointer"
                style={{
                  backgroundColor: 'var(--md-primary)',
                  color: 'var(--md-on-primary)',
                }}
              >
                <Phone className="h-3.5 w-3.5" />
                <span>{pick(language, 'Pick Up', 'उठाएं')}</span>
              </button>
              <button
                type="button"
                onClick={onRejectIncomingCall}
                className="inline-flex items-center gap-1.5 rounded-full border px-4 py-1.5 text-xs font-semibold cursor-pointer"
                style={{
                  borderColor: 'currentColor',
                }}
              >
                <PhoneOff className="h-3.5 w-3.5" />
                <span>{pick(language, 'Reject', 'काटें')}</span>
              </button>
            </div>
          </div>
        )}

        {/* Voice Stage Card */}
        <section
          className="w-full rounded-[28px] px-5 py-5 shadow-sm backdrop-blur-sm"
          style={{
            backgroundColor: 'color-mix(in srgb, var(--md-surface) 78%, transparent)',
          }}
        >
          <div className="flex flex-col items-center">
            <AssistantStatusChip
              status={status}
              isOffline={!networkState.hasInternet}
              language={language}
            />

            <div className="mt-2 flex flex-wrap items-center justify-center gap-2">
              <button
                type="button"
                onClick={onToggleWakeWord}
                className="inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-semibold transition-opacity hover:opacity-85 cursor-pointer"
                style={{
                  backgroundColor:
                    settings.wakeWordEnabled &&
                    permissions.recordAudioGranted &&
                    !isNainaSleeping
                      ? 'var(--md-secondary-container)'
                      : 'var(--md-surface-variant)',
                  color:
                    settings.wakeWordEnabled &&
                    permissions.recordAudioGranted &&
                    !isNainaSleeping
                      ? 'var(--md-on-secondary-container)'
                      : 'var(--md-on-surface-variant)',
                }}
              >
                <Ear className="h-3.5 w-3.5" />
                <span>
                  {!settings.wakeWordEnabled
                    ? pick(language, 'Wake-Up Mode: Off', 'वेक-अप मोड: बंद')
                    : !permissions.recordAudioGranted
                      ? pick(language, 'Enable Wake-Up Mode (Hey Naina)', 'वेक-अप मोड चालू करें (Hey Naina)')
                      : isNainaSleeping
                        ? pick(language, 'Wake-Up Mode: Paused • Say "Hey Naina on"', 'वेक-अप मोड: बंद • "Hey Naina on" बोलें')
                        : sessionRemainingLabel
                          ? pick(
                              language,
                              `Active • ${sessionRemainingLabel} left`,
                              `सक्रिय • ${sessionRemainingLabel} बाकी`
                            )
                          : isWakeListeningActive
                            ? pick(language, 'Wake-Up Mode: Active (Hey Naina)', 'वेक-अप मोड: सक्रिय (Hey Naina)')
                            : pick(language, 'Wake-Up Mode: Ready (Hey Naina)', 'वेक-अप मोड: तैयार (Hey Naina)')}
                </span>
              </button>

              {onStopAssistant &&
                (settings.wakeWordEnabled ||
                  Boolean(sessionRemainingLabel) ||
                  status.type === 'Listening' ||
                  status.type === 'Speaking') && (
                  <button
                    type="button"
                    onClick={onStopAssistant}
                    className="inline-flex items-center gap-1 rounded-full px-3 py-1 text-xs font-semibold text-white transition-opacity hover:opacity-90 cursor-pointer"
                    style={{
                      backgroundColor: 'var(--status-error)',
                    }}
                  >
                    <Square className="h-3 w-3 fill-current" />
                    <span>{pick(language, 'Stop', 'बंद करें')}</span>
                  </button>
                )}
            </div>

            <div className="mt-3">
              <AnimatedMicButton
                status={status}
                onClick={status.type === 'Speaking' ? onStopClick : onMicClick}
              />
            </div>

            <div className="mt-2 w-full">
              <VoiceWaveform status={status} />
            </div>

            <p
              className="mt-3 text-center text-base leading-snug"
              style={{
                color:
                  status.type === 'Error' ? 'var(--status-error)' : 'var(--md-on-surface)',
              }}
            >
              {promptHeadline}
            </p>

            {safeLastActionUrl && status.type !== 'Error' && (
              <a
                href={safeLastActionUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="mt-2.5 inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-semibold transition-opacity hover:opacity-85"
                style={{
                  backgroundColor: 'var(--md-primary-container)',
                  color: 'var(--md-on-primary-container)',
                }}
              >
                <ExternalLink className="h-3.5 w-3.5" />
                <span>{lastActionLabel ?? pick(language, 'Open Link', 'लिंक खोलें')}</span>
              </a>
            )}

            {status.type === 'Error' && (
              <div className="mt-2 flex items-center justify-center gap-1.5">
                <AlertCircle className="h-4 w-4" style={{ color: 'var(--status-error)' }} />
                <button
                  type="button"
                  onClick={onClearError}
                  className="rounded-full px-2.5 py-1 text-xs font-semibold hover:opacity-80 cursor-pointer"
                  style={{ color: 'var(--md-primary)' }}
                >
                  {pick(language, 'Dismiss', 'बंद करें')}
                </button>
              </div>
            )}

            {!permissions.recordAudioGranted && (
              <p
                className="mt-2 text-center text-xs font-medium"
                style={{ color: 'var(--md-on-surface-variant)' }}
              >
                {pick(
                  language,
                  'Microphone permission will be requested when you tap the mic.',
                  'माइक दबाने पर माइक्रोफ़ोन की अनुमति मांगी जाएगी।'
                )}
              </p>
            )}
          </div>
        </section>

        {/* Quick Voice Command Suggestions */}
        <div className="mt-3 flex gap-2 overflow-x-auto pb-1">
          {onSimulateIncomingCall && (
            <button
              type="button"
              onClick={onSimulateIncomingCall}
              className="inline-flex shrink-0 items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-semibold transition-colors hover:opacity-85 cursor-pointer"
              style={{
                borderColor: 'var(--md-primary)',
                backgroundColor: 'var(--md-primary-container)',
                color: 'var(--md-on-primary-container)',
              }}
            >
              <Phone className="h-3.5 w-3.5" />
              <span>{pick(language, 'Simulate Call', 'कॉल टेस्ट')}</span>
            </button>
          )}
          {quickSuggestions.map((sample) => (
            <button
              key={sample}
              type="button"
              onClick={() => onSubmitCommand(sample)}
              className="shrink-0 rounded-lg border px-3 py-1.5 text-xs font-medium transition-colors hover:opacity-85 cursor-pointer"
              style={{
                borderColor: 'color-mix(in srgb, var(--md-outline) 45%, transparent)',
                backgroundColor: 'color-mix(in srgb, var(--md-surface) 72%, transparent)',
                color: 'var(--md-on-surface)',
              }}
            >
              {sample}
            </button>
          ))}
        </div>

        {/* Text Command Bar */}
        <form onSubmit={handleFormSubmit} className="mt-2.5 flex items-center gap-2">
          <input
            type="text"
            maxLength={500}
            value={commandInput}
            onChange={(e) => setCommandInput(e.target.value)}
            placeholder={pick(
              language,
              'Or type a command (e.g. "Call Rahul", "Open YouTube")…',
              'या कमांड लिखें (जैसे "राहुल को कॉल करो", "यूट्यूब खोलो")…'
            )}
            className="flex-1 rounded-full border px-4 py-2 text-sm outline-none transition-colors"
            style={{
              borderColor: 'color-mix(in srgb, var(--md-outline) 45%, transparent)',
              backgroundColor: 'color-mix(in srgb, var(--md-surface) 88%, transparent)',
              color: 'var(--md-on-surface)',
            }}
          />
          <button
            type="submit"
            disabled={!commandInput.trim()}
            aria-label="Send command"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full transition-opacity disabled:opacity-40 cursor-pointer"
            style={{
              backgroundColor: 'var(--md-primary)',
              color: 'var(--md-on-primary)',
            }}
          >
            <Send className="h-4 w-4" />
          </button>
        </form>

        {/* History Header */}
        <div className="mt-3 flex items-center justify-between">
          <h2
            className="text-base font-semibold"
            style={{ color: 'var(--md-on-background)' }}
          >
            {pick(language, 'Command History', 'कमांड इतिहास')}
          </h2>

          {history.length > 0 && (
            <button
              type="button"
              onClick={onClearHistory}
              className="inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-xs font-semibold hover:opacity-80 cursor-pointer"
              style={{ color: 'var(--md-primary)' }}
            >
              <Trash2 className="h-4 w-4" />
              <span>{pick(language, 'Clear', 'साफ़ करें')}</span>
            </button>
          )}
        </div>

        {/* History List */}
        {history.length === 0 ? (
          <div className="flex flex-1 items-center justify-center px-4 py-10">
            <p
              className="text-center text-sm leading-relaxed"
              style={{ color: 'var(--md-on-surface-variant)' }}
            >
              {pick(
                language,
                'Try saying "Call Rahul", "Open YouTube", "Open Camera", or "Search Google for news".',
                'बोलकर देखें: "राहुल को कॉल करो", "यूट्यूब खोलो", "कैमरा खोलो", या "गूगल पर न्यूज़ सर्च करो"। '
              )}
            </p>
          </div>
        ) : (
          <div className="mt-2 flex flex-col gap-2.5 pb-4">
            {history.map((item) => (
              <HistoryCard key={item.id} item={item} language={language} />
            ))}
          </div>
        )}

        <footer
          className="mt-auto pt-4 text-center text-xs font-semibold"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {pick(
            language,
            'App Nirmata: Sahil Kurrey',
            'ऐप निर्माता: Sahil Kurrey'
          )}
        </footer>
      </div>

      {/* Contact Disambiguation Sheet */}
      {contactSelection && (
        <ContactSelectionSheet
          query={contactSelection.query}
          matches={contactSelection.matches}
          language={language}
          onSelectNumber={onContactSelected}
          onDismiss={onDismissContactSheet}
        />
      )}

      {/* Place Disambiguation Sheet (Google Maps Navigation) */}
      {placeSelection && (
        <PlaceSelectionSheet
          query={placeSelection.query}
          candidates={placeSelection.candidates}
          userCoords={placeSelection.userCoords}
          language={language}
          onSelectPlace={onPlaceSelected}
          onDismiss={onDismissPlaceSheet}
        />
      )}

      {/* Call Confirmation Dialog */}
      {pendingCallRequest && (
        <CallConfirmationDialog
          request={pendingCallRequest}
          language={language}
          preferDirectCall={settings.preferDirectCall}
          onConfirmDirectCall={onConfirmDirectCall}
          onOpenDialerFallback={onOpenDialerFallback}
          onRequestCallPermission={onRequestCallPermission}
          onDismiss={onDismissCallDialog}
        />
      )}

      {/* Permission Rationale Dialog */}
      {activePermissionPrompt && (
        <PermissionRationaleDialog
          prompt={activePermissionPrompt}
          language={language}
          onProceedPermission={onProceedPermission}
          onOpenSettings={onOpenAppSettingsFromPrompt}
          onDismiss={onDismissPermissionDialog}
        />
      )}

      {/* In-App Camera Modal */}
      {cameraOpen && (
        <CameraPreviewDialog language={language} onDismiss={onDismissCamera} />
      )}
    </div>
  );
}
