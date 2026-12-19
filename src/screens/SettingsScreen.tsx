import { useEffect, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  Lock,
  Plus,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import {
  AssistantLanguage,
  AssistantSettings,
  ContactMatch,
  LANGUAGE_META,
  PermissionName,
  PermissionStatusSnapshot,
  SecureSaveFeedback,
  SecurityAssessment,
} from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';
import { PhoneNumberValidator } from '../utils/phoneNumberValidator';

interface SettingsScreenProps {
  settings: AssistantSettings;
  permissions: PermissionStatusSnapshot;
  securityAssessment: SecurityAssessment;
  saveFeedback: SecureSaveFeedback;
  contacts: ContactMatch[];
  onBack: () => void;
  onLanguageSelected: (language: AssistantLanguage) => void;
  onSaveBackendUrl: (url: string) => void;
  onSaveAuthToken: (token: string) => void;
  onClearSecureSecrets: () => void;
  onClearFeedback: () => void;
  onAutoSpeakChanged: (enabled: boolean) => void;
  onPreferDirectCallChanged: (enabled: boolean) => void;
  onWakeWordChanged: (enabled: boolean) => void;
  onThemeModeChanged: (darkMode: boolean | null) => void;
  onRequestPermission: (permission: PermissionName) => void;
  onTogglePermission: (permission: PermissionName, granted: boolean) => void;
  onAddContact: (displayName: string, phoneNumber: string) => void;
  onDeleteContact: (id: string) => void;
  onClearHistory: () => void;
}

export function SettingsScreen({
  settings,
  permissions,
  securityAssessment,
  saveFeedback,
  contacts,
  onBack,
  onLanguageSelected,
  onSaveBackendUrl,
  onSaveAuthToken,
  onClearSecureSecrets,
  onClearFeedback,
  onAutoSpeakChanged,
  onPreferDirectCallChanged,
  onWakeWordChanged,
  onThemeModeChanged,
  onRequestPermission,
  onTogglePermission,
  onAddContact,
  onDeleteContact,
  onClearHistory,
}: SettingsScreenProps) {
  const language = settings.preferredLanguage;
  const [urlInput, setUrlInput] = useState(settings.aiBackendUrl);
  const [tokenInput, setTokenInput] = useState('');
  const [contactNameInput, setContactNameInput] = useState('');
  const [contactPhoneInput, setContactPhoneInput] = useState('');
  const [contactError, setContactError] = useState<string | null>(null);

  useEffect(() => {
    setUrlInput(settings.aiBackendUrl);
  }, [settings.aiBackendUrl]);

  const feedbackMessage = (() => {
    switch (saveFeedback) {
      case 'Idle':
        return null;
      case 'UrlSaved':
        return pick(language, 'HTTPS URL saved securely.', 'HTTPS URL सुरक्षित रूप से सहेजा गया।');
      case 'InvalidHttpsUrl':
        return pick(
          language,
          'Invalid URL. Must start with https:// and have a valid host.',
          'अमान्य URL। https:// से शुरू होना आवश्यक है।'
        );
      case 'TokenSaved':
        return pick(
          language,
          'Token kept securely in memory for this session only.',
          'टोकन केवल इस सेशन के लिए सुरक्षित मेमोरी में रखा गया है।'
        );
      case 'SecretsCleared':
        return pick(language, 'Stored secrets cleared.', 'सहेजे गए सीक्रेट हटा दिए गए।');
      case 'StorageUnavailable':
        return pick(
          language,
          'Secure storage unavailable in this context.',
          'इस संदर्भ में सुरक्षित स्टोरेज उपलब्ध नहीं है।'
        );
    }
  })();

  const securityText = (() => {
    if (securityAssessment.isTamperSuspected) {
      return pick(
        language,
        'Tamper warning detected. Online token transmission is blocked.',
        'टेम्पर चेतावनी पाई गई। ऑनलाइन टोकन भेजना अवरुद्ध है।'
      );
    }
    if (!securityAssessment.isSecureStorageAvailable) {
      return pick(
        language,
        'Secure storage context (HTTPS/localhost) is limited in this browser.',
        'इस ब्राउज़र में सुरक्षित स्टोरेज (HTTPS/localhost) सीमित है।'
      );
    }
    return pick(
      language,
      'HTTPS-only transport and secure browser context storage are active.',
      'HTTPS-केवल नेटवर्क और सुरक्षित ब्राउज़र स्टोरेज सक्रिय है।'
    );
  })();

  return (
    <div
      className="flex min-h-full w-full justify-center"
      style={{ background: 'var(--bg-gradient)' }}
    >
      <div className="flex min-h-full w-full max-w-2xl flex-col px-4 pb-8 pt-2 sm:px-6">
        {/* Top App Bar */}
        <header className="flex items-center gap-2 py-2.5">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back"
            className="rounded-full p-2 transition-colors hover:bg-black/5 dark:hover:bg-white/10 cursor-pointer"
            style={{ color: 'var(--md-on-background)' }}
          >
            <ArrowLeft className="h-6 w-6" />
          </button>
          <h1
            className="text-xl font-semibold"
            style={{ color: 'var(--md-on-background)' }}
          >
            {pick(language, 'Assistant Settings', 'सहायक सेटिंग्स')}
          </h1>
        </header>

        <div className="mt-2 flex flex-col gap-3.5">
          {/* Security & Integrity */}
          <SettingsSectionCard title={pick(language, 'Security & Integrity', 'सुरक्षा और अखंडता')}>
            <div className="flex items-start gap-2.5">
              {securityAssessment.hasWarnings ? (
                <AlertTriangle
                  className="mt-0.5 h-5 w-5 shrink-0"
                  style={{ color: 'var(--status-offline)' }}
                />
              ) : (
                <ShieldCheck
                  className="mt-0.5 h-5 w-5 shrink-0"
                  style={{ color: 'var(--md-primary)' }}
                />
              )}
              <p
                className="text-sm leading-relaxed"
                style={{
                  color: securityAssessment.hasWarnings
                    ? 'var(--status-offline)'
                    : 'var(--md-on-surface-variant)',
                }}
              >
                {securityText}
              </p>
            </div>
          </SettingsSectionCard>

          {/* Voice Language */}
          <SettingsSectionCard title={pick(language, 'Voice Language', 'आवाज़ की भाषा')}>
            <div className="flex flex-wrap gap-2.5">
              {(['ENGLISH', 'HINDI'] as AssistantLanguage[]).map((lang) => {
                const selected = settings.preferredLanguage === lang;
                return (
                  <button
                    key={lang}
                    type="button"
                    onClick={() => onLanguageSelected(lang)}
                    className="rounded-lg border px-3.5 py-1.5 text-sm font-medium transition-colors cursor-pointer"
                    style={{
                      backgroundColor: selected
                        ? 'var(--md-secondary-container)'
                        : 'transparent',
                      color: selected
                        ? 'var(--md-on-secondary-container)'
                        : 'var(--md-on-surface-variant)',
                      borderColor: selected
                        ? 'transparent'
                        : 'color-mix(in srgb, var(--md-outline) 50%, transparent)',
                    }}
                  >
                    {LANGUAGE_META[lang].displayName}
                  </button>
                );
              })}
            </div>
          </SettingsSectionCard>

          {/* Voice & Calling */}
          <SettingsSectionCard title={pick(language, 'Voice & Calling', 'वॉइस और कॉलिंग')}>
            <div className="flex flex-col gap-3.5">
              <ToggleSettingRow
                title={pick(
                  language,
                  'Speak Responses Automatically',
                  'उत्तर अपने आप बोलकर सुनाएं'
                )}
                subtitle={pick(
                  language,
                  'Use Text-to-Speech for command feedback',
                  'कमांड उत्तर सुनाने के लिए टेक्स्ट-टू-स्पीच का उपयोग करें'
                )}
                checked={settings.autoSpeakResponses}
                onChange={onAutoSpeakChanged}
              />
              <ToggleSettingRow
                title={pick(
                  language,
                  'Direct Calling (ACTION_CALL)',
                  'डायरेक्ट कॉलिंग (ACTION_CALL)'
                )}
                subtitle={pick(
                  language,
                  'Place confirmed calls directly when granted; otherwise open dialer',
                  'अनुमति होने पर पुष्टि के बाद सीधे कॉल करें; अन्यथा डायलर खोलें'
                )}
                checked={settings.preferDirectCall}
                onChange={onPreferDirectCallChanged}
              />
              <ToggleSettingRow
                title={pick(
                  language,
                  'Background Wake Word ("Hey Naina")',
                  'बैकग्राउंड वेक वर्ड ("Hey Naina")'
                )}
                subtitle={pick(
                  language,
                  'Keep listening offline & online and activate automatically on "Hey Naina"',
                  'ऑफ़लाइन और ऑनलाइन सुनते रहें और "Hey Naina" बोलने पर सक्रिय हों'
                )}
                checked={settings.wakeWordEnabled}
                onChange={onWakeWordChanged}
              />
            </div>
          </SettingsSectionCard>

          {/* Online AI Backend */}
          <SettingsSectionCard
            title={pick(language, 'Online AI Backend (HTTPS)', 'ऑनलाइन AI बैकएंड (HTTPS)')}
          >
            <p
              className="text-sm leading-relaxed"
              style={{ color: 'var(--md-on-surface-variant)' }}
            >
              {pick(
                language,
                'HTTPS-only is enforced (internal/private hosts blocked). Optional Bearer token stays in memory for this session only and is never saved to browser storage.',
                'केवल सार्वजनिक HTTPS की अनुमति है। वैकल्पिक Bearer टोकन केवल इस सेशन की मेमोरी में रहता है और ब्राउज़र स्टोरेज में सेव नहीं होता।'
              )}
            </p>

            <input
              type="url"
              maxLength={2048}
              autoComplete="off"
              spellCheck={false}
              value={urlInput}
              onChange={(e) => {
                setUrlInput(e.target.value);
                onClearFeedback();
              }}
              placeholder="https://your-backend.example.com/api/assistant"
              className="mt-3 w-full rounded-xl border px-3.5 py-2.5 text-sm outline-none"
              style={{
                borderColor: 'var(--md-outline)',
                backgroundColor: 'transparent',
                color: 'var(--md-on-surface)',
              }}
            />

            <button
              type="button"
              onClick={() => onSaveBackendUrl(urlInput)}
              className="mt-2.5 rounded-full px-5 py-2 text-sm font-semibold transition-opacity hover:opacity-90 cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary)',
                color: 'var(--md-on-primary)',
              }}
            >
              {pick(language, 'Save HTTPS URL', 'HTTPS URL सहेजें')}
            </button>

            {feedbackMessage &&
              (saveFeedback === 'UrlSaved' || saveFeedback === 'InvalidHttpsUrl') && (
                <p
                  className="mt-2 text-xs font-semibold"
                  style={{
                    color:
                      saveFeedback === 'InvalidHttpsUrl'
                        ? 'var(--status-error)'
                        : 'var(--md-primary)',
                  }}
                >
                  {feedbackMessage}
                </p>
              )}

            <div className="relative mt-4">
              <Lock
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2"
                style={{ color: 'var(--md-on-surface-variant)' }}
              />
              <input
                type="password"
                maxLength={4096}
                autoComplete="new-password"
                spellCheck={false}
                value={tokenInput}
                onChange={(e) => {
                  setTokenInput(e.target.value);
                  onClearFeedback();
                }}
                placeholder={
                  settings.hasAuthToken
                    ? pick(
                        language,
                        'Bearer Token (Configured — enter to replace)',
                        'टोकन सहेजा गया (बदलने के लिए दर्ज करें)'
                      )
                    : pick(language, 'Optional Bearer Auth Token', 'वैकल्पिक Bearer Auth टोकन')
                }
                className="w-full rounded-xl border py-2.5 pl-9 pr-3.5 text-sm outline-none"
                style={{
                  borderColor: 'var(--md-outline)',
                  backgroundColor: 'transparent',
                  color: 'var(--md-on-surface)',
                }}
              />
            </div>

            <div className="mt-2.5 flex items-center gap-2.5">
              <button
                type="button"
                disabled={!tokenInput.trim()}
                onClick={() => {
                  onSaveAuthToken(tokenInput);
                  setTokenInput('');
                }}
                className="rounded-full px-5 py-2 text-sm font-semibold transition-opacity hover:opacity-90 disabled:opacity-45 cursor-pointer"
                style={{
                  backgroundColor: 'var(--md-primary)',
                  color: 'var(--md-on-primary)',
                }}
              >
                {pick(language, 'Save Token', 'टोकन सहेजें')}
              </button>

              {(settings.hasAuthToken || settings.aiBackendUrl.trim().length > 0) && (
                <button
                  type="button"
                  onClick={() => {
                    setTokenInput('');
                    setUrlInput('');
                    onClearSecureSecrets();
                  }}
                  className="rounded-full px-3.5 py-2 text-sm font-semibold hover:opacity-80 cursor-pointer"
                  style={{ color: 'var(--md-primary)' }}
                >
                  {pick(language, 'Clear Secrets', 'सीक्रेट हटाएं')}
                </button>
              )}
            </div>

            {feedbackMessage &&
              saveFeedback !== 'UrlSaved' &&
              saveFeedback !== 'InvalidHttpsUrl' && (
                <p
                  className="mt-2 text-xs font-semibold"
                  style={{
                    color:
                      saveFeedback === 'StorageUnavailable'
                        ? 'var(--status-error)'
                        : 'var(--md-primary)',
                  }}
                >
                  {feedbackMessage}
                </p>
              )}
          </SettingsSectionCard>

          {/* Appearance */}
          <SettingsSectionCard title={pick(language, 'Appearance', 'थीम')}>
            <div className="flex flex-wrap gap-2">
              {[
                { value: null, label: pick(language, 'System', 'सिस्टम') },
                { value: false, label: pick(language, 'Light', 'लाइट') },
                { value: true, label: pick(language, 'Dark', 'डार्क') },
              ].map((opt) => {
                const selected = settings.darkModeOverride === opt.value;
                return (
                  <button
                    key={String(opt.value)}
                    type="button"
                    onClick={() => onThemeModeChanged(opt.value)}
                    className="rounded-lg border px-3.5 py-1.5 text-sm font-medium transition-colors cursor-pointer"
                    style={{
                      backgroundColor: selected
                        ? 'var(--md-secondary-container)'
                        : 'transparent',
                      color: selected
                        ? 'var(--md-on-secondary-container)'
                        : 'var(--md-on-surface-variant)',
                      borderColor: selected
                        ? 'transparent'
                        : 'color-mix(in srgb, var(--md-outline) 50%, transparent)',
                    }}
                  >
                    {opt.label}
                  </button>
                );
              })}
            </div>
          </SettingsSectionCard>

          {/* Permissions */}
          <SettingsSectionCard title={pick(language, 'Permissions', 'अनुमतियाँ')}>
            <div className="flex flex-col gap-3">
              <PermissionStatusRow
                name={pick(language, 'Microphone (RECORD_AUDIO)', 'माइक्रोफ़ोन (RECORD_AUDIO)')}
                granted={permissions.recordAudioGranted}
                language={language}
                onAllow={() => onRequestPermission('RECORD_AUDIO')}
                onRevoke={() => onTogglePermission('RECORD_AUDIO', false)}
              />
              <PermissionStatusRow
                name={pick(language, 'Contacts (READ_CONTACTS)', 'कॉन्टैक्ट्स (READ_CONTACTS)')}
                granted={permissions.readContactsGranted}
                language={language}
                onAllow={() => onTogglePermission('READ_CONTACTS', true)}
                onRevoke={() => onTogglePermission('READ_CONTACTS', false)}
              />
              <PermissionStatusRow
                name={pick(language, 'Phone Call (CALL_PHONE)', 'फ़ोन कॉल (CALL_PHONE)')}
                granted={permissions.callPhoneGranted}
                language={language}
                onAllow={() => onTogglePermission('CALL_PHONE', true)}
                onRevoke={() => onTogglePermission('CALL_PHONE', false)}
              />
              <PermissionStatusRow
                name={pick(
                  language,
                  'Incoming Call Detect (READ_PHONE_STATE)',
                  'कॉल पहचान (READ_PHONE_STATE)'
                )}
                granted={permissions.readPhoneStateGranted}
                language={language}
                onAllow={() => onTogglePermission('READ_PHONE_STATE', true)}
                onRevoke={() => onTogglePermission('READ_PHONE_STATE', false)}
              />
              <PermissionStatusRow
                name={pick(
                  language,
                  'Pick Up / Reject Call (ANSWER_PHONE_CALLS)',
                  'कॉल उठाएं / काटें (ANSWER_PHONE_CALLS)'
                )}
                granted={permissions.answerPhoneCallsGranted}
                language={language}
                onAllow={() => onTogglePermission('ANSWER_PHONE_CALLS', true)}
                onRevoke={() => onTogglePermission('ANSWER_PHONE_CALLS', false)}
              />
            </div>
          </SettingsSectionCard>

          {/* Local Contacts */}
          <SettingsSectionCard title={pick(language, 'Local Contacts', 'स्थानीय कॉन्टैक्ट्स')}>
            <p
              className="text-sm leading-relaxed"
              style={{ color: 'var(--md-on-surface-variant)' }}
            >
              {pick(
                language,
                'Add contacts stored locally in your browser for offline voice calling.',
                'ऑफ़लाइन वॉइस कॉलिंग के लिए अपने ब्राउज़र में स्थानीय कॉन्टैक्ट्स जोड़ें।'
              )}
            </p>

            <div className="mt-3 flex flex-col gap-2 sm:flex-row">
              <input
                type="text"
                maxLength={80}
                value={contactNameInput}
                onChange={(e) => {
                  setContactNameInput(e.target.value);
                  setContactError(null);
                }}
                placeholder={pick(language, 'Contact name', 'कॉन्टैक्ट नाम')}
                className="flex-1 rounded-xl border px-3 py-2 text-sm outline-none"
                style={{
                  borderColor: 'var(--md-outline)',
                  backgroundColor: 'transparent',
                  color: 'var(--md-on-surface)',
                }}
              />
              <input
                type="tel"
                maxLength={24}
                value={contactPhoneInput}
                onChange={(e) => {
                  setContactPhoneInput(e.target.value);
                  setContactError(null);
                }}
                placeholder={pick(language, 'Phone number (+91…)', 'फ़ोन नंबर (+91…)')}
                className="flex-1 rounded-xl border px-3 py-2 text-sm outline-none"
                style={{
                  borderColor: 'var(--md-outline)',
                  backgroundColor: 'transparent',
                  color: 'var(--md-on-surface)',
                }}
              />
              <button
                type="button"
                onClick={() => {
                  const name = contactNameInput.trim();
                  const num = contactPhoneInput.trim();
                  if (!name || !PhoneNumberValidator.isValid(num)) {
                    setContactError(
                      pick(
                        language,
                        'Enter a valid name and 7–15 digit phone number.',
                        'मान्य नाम और 7–15 अंकों का फ़ोन नंबर दर्ज करें।'
                      )
                    );
                    return;
                  }
                  onAddContact(name, num);
                  setContactNameInput('');
                  setContactPhoneInput('');
                  setContactError(null);
                }}
                className="inline-flex items-center justify-center gap-1 rounded-full px-4 py-2 text-sm font-semibold cursor-pointer"
                style={{
                  backgroundColor: 'var(--md-primary)',
                  color: 'var(--md-on-primary)',
                }}
              >
                <Plus className="h-4 w-4" />
                <span>{pick(language, 'Add', 'जोड़ें')}</span>
              </button>
            </div>

            {contactError && (
              <p className="mt-1.5 text-xs font-semibold" style={{ color: 'var(--status-error)' }}>
                {contactError}
              </p>
            )}

            <div className="mt-3 flex flex-col divide-y divide-black/10 dark:divide-white/10">
              {contacts.map((contact) => (
                <div key={contact.id} className="flex items-center justify-between gap-2 py-2">
                  <div>
                    <div className="text-sm font-semibold" style={{ color: 'var(--md-on-surface)' }}>
                      {contact.displayName}
                    </div>
                    <div className="text-xs" style={{ color: 'var(--md-on-surface-variant)' }}>
                      {contact.phoneNumbers.map((p) => `${p.number} (${p.label})`).join(' • ')}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onDeleteContact(contact.id)}
                    aria-label={`Delete ${contact.displayName}`}
                    className="rounded-full p-1.5 hover:opacity-75 cursor-pointer"
                    style={{ color: 'var(--status-error)' }}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              ))}
            </div>
          </SettingsSectionCard>

          {/* History */}
          <SettingsSectionCard title={pick(language, 'History', 'इतिहास')}>
            <button
              type="button"
              onClick={onClearHistory}
              className="rounded-full border px-4 py-2 text-sm font-semibold hover:opacity-80 cursor-pointer"
              style={{
                borderColor: 'var(--md-outline)',
                color: 'var(--md-primary)',
              }}
            >
              {pick(language, 'Clear Command History', 'कमांड इतिहास साफ़ करें')}
            </button>
          </SettingsSectionCard>

          {/* Creator & Features */}
          <SettingsSectionCard
            title={pick(language, 'About & Features', 'ऐप निर्माता और विशेषताएं')}
          >
            <p
              className="text-sm font-bold"
              style={{ color: 'var(--md-on-surface)' }}
            >
              {pick(language, 'App Nirmata: Sahil Kurrey', 'ऐप निर्माता: Sahil Kurrey')}
            </p>
            <ul
              className="mt-2 list-disc space-y-1 pl-5 text-xs leading-relaxed"
              style={{ color: 'var(--md-on-surface-variant)' }}
            >
              <li>
                {pick(
                  language,
                  'Smart voice calling: exact saved names call directly; similar or duplicate names ask before calling.',
                  'स्मार्ट वॉइस कॉलिंग: पूरा सही नाम मिलते ही सीधे कॉल, समान या दोहरा नाम होने पर पूछकर कॉल।'
                )}
              </li>
              <li>
                {pick(
                  language,
                  'Google Maps voice navigation: finds nearby matching villages/places using your location and asks if multiple share the same name.',
                  'गूगल मैप्स वॉइस नेविगेशन: लोकेशन से आस-पास के गाँव/जगह खोजता है, नाम एक जैसा हो तो पूछकर और साफ़ हो तो सीधे नेविगेशन चालू करता है।'
                )}
              </li>
              <li>
                {pick(
                  language,
                  '1-hour continuous listening mode with a dedicated Stop button and "Hey Naina" wake word.',
                  '1 घंटे तक लगातार सुनने वाला मोड, अलग Stop बटन और "Hey Naina" वेक वर्ड के साथ।'
                )}
              </li>
              <li>
                {pick(
                  language,
                  'Offline apps, camera, time/date, internet status, bilingual Hindi & English voice, and secure HTTPS AI backend.',
                  'ऑफ़लाइन ऐप्स, कैमरा, समय/तारीख, इंटरनेट स्थिति, हिंदी और अंग्रेज़ी आवाज़, और सुरक्षित HTTPS AI बैकएंड।'
                )}
              </li>
            </ul>
          </SettingsSectionCard>
        </div>
      </div>
    </div>
  );
}

function SettingsSectionCard({
  title,
  children,
}: {
  title: string;
  children: React.ReactNode;
}) {
  return (
    <section
      className="w-full rounded-[22px] p-4 shadow-sm"
      style={{
        backgroundColor: 'color-mix(in srgb, var(--md-surface) 88%, transparent)',
      }}
    >
      <h2
        className="mb-2.5 text-base font-semibold"
        style={{ color: 'var(--md-primary)' }}
      >
        {title}
      </h2>
      {children}
    </section>
  );
}

function ToggleSettingRow({
  title,
  subtitle,
  checked,
  onChange,
}: {
  title: string;
  subtitle: string;
  checked: boolean;
  onChange: (value: boolean) => void;
}) {
  return (
    <div className="flex items-center justify-between gap-3">
      <div className="flex-1">
        <div className="text-base font-normal" style={{ color: 'var(--md-on-surface)' }}>
          {title}
        </div>
        <div
          className="text-sm leading-snug"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {subtitle}
        </div>
      </div>

      <button
        type="button"
        role="switch"
        aria-checked={checked}
        onClick={() => onChange(!checked)}
        className="relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors cursor-pointer"
        style={{
          backgroundColor: checked ? 'var(--md-primary)' : 'var(--md-surface-variant)',
          border: checked ? 'none' : '1px solid var(--md-outline)',
        }}
      >
        <span
          className={`inline-block h-5 w-5 transform rounded-full transition-transform ${
            checked ? 'translate-x-6' : 'translate-x-1'
          }`}
          style={{
            backgroundColor: checked ? 'var(--md-on-primary)' : 'var(--md-outline)',
          }}
        />
      </button>
    </div>
  );
}

function PermissionStatusRow({
  name,
  granted,
  language,
  onAllow,
  onRevoke,
}: {
  name: string;
  granted: boolean;
  language: AssistantLanguage;
  onAllow: () => void;
  onRevoke: () => void;
}) {
  return (
    <div className="flex items-center justify-between gap-2">
      <div>
        <div className="text-sm" style={{ color: 'var(--md-on-surface)' }}>
          {name}
        </div>
        <div
          className="text-xs font-semibold"
          style={{
            color: granted ? 'var(--md-primary)' : 'var(--status-error)',
          }}
        >
          {granted
            ? pick(language, 'Granted', 'अनुमति मिली')
            : pick(language, 'Not granted', 'अनुमति नहीं')}
        </div>
      </div>

      {!granted ? (
        <button
          type="button"
          onClick={onAllow}
          className="rounded-full border px-3.5 py-1 text-xs font-semibold hover:opacity-80 cursor-pointer"
          style={{
            borderColor: 'var(--md-outline)',
            color: 'var(--md-primary)',
          }}
        >
          {pick(language, 'Allow', 'अनुमति दें')}
        </button>
      ) : (
        <button
          type="button"
          onClick={onRevoke}
          className="rounded-full px-3 py-1 text-xs font-semibold hover:opacity-80 cursor-pointer"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {pick(language, 'Revoke', 'वापस लें')}
        </button>
      )}
    </div>
  );
}
