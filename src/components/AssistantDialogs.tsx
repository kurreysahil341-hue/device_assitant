import { useEffect, useRef, useState } from 'react';
import { Camera, Phone, User, X } from 'lucide-react';
import {
  AssistantLanguage,
  ContactMatch,
  PendingCallRequest,
  PermissionPromptState,
} from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';

interface ContactSelectionSheetProps {
  query: string;
  matches: ContactMatch[];
  language: AssistantLanguage;
  onSelectNumber: (displayName: StringOrStr, phoneNumber: string) => void;
  onDismiss: () => void;
}
type StringOrStr = string;

export function ContactSelectionSheet({
  query,
  matches,
  language,
  onSelectNumber,
  onDismiss,
}: ContactSelectionSheetProps) {
  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/45 backdrop-blur-[2px] sm:items-center sm:p-4"
      onClick={onDismiss}
    >
      <div
        className="w-full max-w-md rounded-t-[28px] p-5 shadow-2xl sm:rounded-[28px]"
        style={{
          backgroundColor: 'var(--md-surface)',
          color: 'var(--md-on-surface)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-3 flex items-center justify-between gap-2">
          <h2 className="text-lg font-semibold">
            {pick(
              language,
              `Select a contact for "${query}"`,
              `"${query}" के लिए कॉन्टैक्ट चुनें`
            )}
          </h2>
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Close"
            className="rounded-full p-1.5 hover:opacity-75 cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="flex max-h-[60vh] flex-col gap-2.5 overflow-y-auto pb-2">
          {matches.map((contact) => (
            <div
              key={contact.id}
              className="rounded-2xl p-3.5"
              style={{
                backgroundColor: 'color-mix(in srgb, var(--md-surface-variant) 55%, transparent)',
              }}
            >
              <div className="flex items-center gap-2">
                <User className="h-5 w-5" style={{ color: 'var(--md-primary)' }} />
                <span className="text-base font-semibold">{contact.displayName}</span>
              </div>

              <div className="mt-2 flex flex-col divide-y divide-black/10 dark:divide-white/10">
                {contact.phoneNumbers.map((phone) => (
                  <button
                    key={phone.number}
                    type="button"
                    onClick={() => onSelectNumber(contact.displayName, phone.number)}
                    className="flex w-full items-center justify-between py-2 text-left transition-opacity hover:opacity-80 cursor-pointer"
                  >
                    <div>
                      <div className="text-base">{phone.number}</div>
                      <div
                        className="text-xs font-semibold"
                        style={{ color: 'var(--md-on-surface-variant)' }}
                      >
                        {phone.label}
                      </div>
                    </div>
                    <Phone className="h-5 w-5" style={{ color: 'var(--md-primary)' }} />
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

interface CallConfirmationDialogProps {
  request: PendingCallRequest;
  language: AssistantLanguage;
  preferDirectCall: boolean;
  onConfirmDirectCall: () => void;
  onOpenDialerFallback: () => void;
  onRequestCallPermission: () => void;
  onDismiss: () => void;
}

export function CallConfirmationDialog({
  request,
  language,
  preferDirectCall,
  onConfirmDirectCall,
  onOpenDialerFallback,
  onRequestCallPermission,
  onDismiss,
}: CallConfirmationDialogProps) {
  const canDirectCall = preferDirectCall && request.hasCallPermission;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/45 p-4 backdrop-blur-[2px]"
      onClick={onDismiss}
    >
      <div
        className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl"
        style={{
          backgroundColor: 'var(--md-surface)',
          color: 'var(--md-on-surface)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex flex-col items-center text-center">
          <Phone className="mb-3 h-7 w-7" style={{ color: 'var(--md-primary)' }} />
          <h2 className="text-xl font-semibold">
            {pick(language, 'Confirm Phone Call', 'फ़ोन कॉल की पुष्टि करें')}
          </h2>
        </div>

        <div className="mt-4 space-y-2 text-center">
          <div className="text-base font-medium whitespace-pre-line">
            {request.displayName
              ? `${request.displayName}\n${request.phoneNumber}`
              : request.phoneNumber}
          </div>

          {!request.hasCallPermission && preferDirectCall && (
            <p
              className="text-sm leading-relaxed"
              style={{ color: 'var(--md-on-surface-variant)' }}
            >
              {pick(
                language,
                'Direct call permission is not granted. You can open the dialer immediately, or grant Call Phone permission for direct calling.',
                'डायरेक्ट कॉल अनुमति नहीं दी गई है। आप तुरंत डायलर खोल सकते हैं या सीधे कॉल के लिए अनुमति दे सकते हैं।'
              )}
            </p>
          )}
        </div>

        <div className="mt-6 flex flex-wrap items-center justify-end gap-2">
          <button
            type="button"
            onClick={onDismiss}
            className="rounded-full px-4 py-2 text-sm font-semibold hover:opacity-80 cursor-pointer"
            style={{ color: 'var(--md-primary)' }}
          >
            {pick(language, 'Cancel', 'रद्द करें')}
          </button>

          {!request.hasCallPermission && preferDirectCall && (
            <button
              type="button"
              onClick={onRequestCallPermission}
              className="rounded-full border px-4 py-2 text-sm font-semibold hover:opacity-80 cursor-pointer"
              style={{
                borderColor: 'var(--md-outline)',
                color: 'var(--md-primary)',
              }}
            >
              {pick(language, 'Allow Direct Call', 'सीधी कॉल अनुमति')}
            </button>
          )}

          {canDirectCall ? (
            <button
              type="button"
              onClick={onConfirmDirectCall}
              className="rounded-full px-5 py-2 text-sm font-semibold cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary)',
                color: 'var(--md-on-primary)',
              }}
            >
              {pick(language, 'Call Now', 'अभी कॉल करें')}
            </button>
          ) : (
            <button
              type="button"
              onClick={onOpenDialerFallback}
              className="rounded-full px-5 py-2 text-sm font-semibold cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary)',
                color: 'var(--md-on-primary)',
              }}
            >
              {pick(language, 'Open Dialer', 'डायलर खोलें')}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}

interface PermissionRationaleDialogProps {
  prompt: PermissionPromptState;
  language: AssistantLanguage;
  onProceedPermission: () => void;
  onOpenSettings: () => void;
  onDismiss: () => void;
}

export function PermissionRationaleDialog({
  prompt,
  language,
  onProceedPermission,
  onOpenSettings,
  onDismiss,
}: PermissionRationaleDialogProps) {
  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/45 p-4 backdrop-blur-[2px]"
      onClick={onDismiss}
    >
      <div
        className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl"
        style={{
          backgroundColor: 'var(--md-surface)',
          color: 'var(--md-on-surface)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <h2 className="text-xl font-semibold">{prompt.title}</h2>
        <p
          className="mt-3 text-sm leading-relaxed"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {prompt.rationale}
        </p>

        <div className="mt-6 flex items-center justify-end gap-2">
          <button
            type="button"
            onClick={onDismiss}
            className="rounded-full px-4 py-2 text-sm font-semibold hover:opacity-80 cursor-pointer"
            style={{ color: 'var(--md-primary)' }}
          >
            {pick(language, 'Not Now', 'अभी नहीं')}
          </button>

          {prompt.isPermanentlyDenied ? (
            <button
              type="button"
              onClick={onOpenSettings}
              className="rounded-full px-5 py-2 text-sm font-semibold cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary)',
                color: 'var(--md-on-primary)',
              }}
            >
              {pick(language, 'Open App Settings', 'ऐप सेटिंग्स खोलें')}
            </button>
          ) : (
            <button
              type="button"
              onClick={onProceedPermission}
              className="rounded-full px-5 py-2 text-sm font-semibold cursor-pointer"
              style={{
                backgroundColor: 'var(--md-primary)',
                color: 'var(--md-on-primary)',
              }}
            >
              {pick(language, 'Continue', 'जारी रखें')}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}

interface CameraPreviewDialogProps {
  language: AssistantLanguage;
  onDismiss: () => void;
}

export function CameraPreviewDialog({ language, onDismiss }: CameraPreviewDialogProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    let stream: MediaStream | null = null;
    let active = true;

    async function startCamera() {
      if (!navigator.mediaDevices?.getUserMedia) {
        setErrorMsg(
          pick(
            language,
            'Camera API is not supported in this browser.',
            'इस ब्राउज़र में कैमरा उपलब्ध नहीं है।'
          )
        );
        return;
      }
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: true });
        if (!active) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
        }
      } catch {
        setErrorMsg(
          pick(
            language,
            'Camera permission was denied or no camera device is connected.',
            'कैमरा अनुमति नहीं मिली या कोई कैमरा उपलब्ध नहीं है।'
          )
        );
      }
    }

    void startCamera();
    return () => {
      active = false;
      if (stream) {
        stream.getTracks().forEach((t) => t.stop());
      }
    };
  }, [language]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-[2px]"
      onClick={onDismiss}
    >
      <div
        className="w-full max-w-md rounded-[28px] p-5 shadow-2xl"
        style={{
          backgroundColor: 'var(--md-surface)',
          color: 'var(--md-on-surface)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-3 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Camera className="h-5 w-5" style={{ color: 'var(--md-primary)' }} />
            <h2 className="text-lg font-semibold">
              {pick(language, 'Camera', 'कैमरा')}
            </h2>
          </div>
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Close"
            className="rounded-full p-1.5 hover:opacity-75 cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {errorMsg ? (
          <div
            className="rounded-2xl p-6 text-center text-sm"
            style={{
              backgroundColor: 'var(--md-surface-variant)',
              color: 'var(--md-on-surface-variant)',
            }}
          >
            {errorMsg}
          </div>
        ) : (
          <video
            ref={videoRef}
            autoPlay
            playsInline
            muted
            className="aspect-video w-full rounded-2xl bg-black object-cover"
          />
        )}
      </div>
    </div>
  );
}
