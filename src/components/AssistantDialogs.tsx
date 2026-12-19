import { useEffect, useRef, useState } from 'react';
import { Camera, MapPin, Navigation, Phone, User, X } from 'lucide-react';
import {
  AdvancedMarker,
  Map as GoogleMap,
  Pin,
} from '@vis.gl/react-google-maps';
import {
  AssistantLanguage,
  ContactMatch,
  PendingCallRequest,
  PermissionPromptState,
  PlaceCandidate,
  UserCoordinates,
} from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';
import {
  MAPS_API_KEY,
  extractShortArea,
  formatDistanceLabel,
} from '../utils/mapsNavigation';
import { InputSanitizer } from '../utils/inputSanitizer';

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

interface PlaceSelectionSheetProps {
  query: string;
  candidates: PlaceCandidate[];
  userCoords: UserCoordinates | null;
  language: AssistantLanguage;
  onSelectPlace: (place: PlaceCandidate) => void;
  onDismiss: () => void;
}

export function PlaceSelectionSheet({
  query,
  candidates,
  userCoords,
  language,
  onSelectPlace,
  onDismiss,
}: PlaceSelectionSheetProps) {
  const defaultCenter = userCoords ??
    (candidates[0] ? { lat: candidates[0].lat, lng: candidates[0].lng } : { lat: 21.2514, lng: 81.6296 });

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/50 backdrop-blur-[2px] sm:items-center sm:p-4"
      onClick={onDismiss}
    >
      <div
        className="w-full max-w-lg rounded-t-[28px] p-5 shadow-2xl sm:rounded-[28px]"
        style={{
          backgroundColor: 'var(--md-surface)',
          color: 'var(--md-on-surface)',
        }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-2 flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <MapPin className="h-5 w-5" style={{ color: 'var(--md-primary)' }} />
            <h2 className="text-base font-semibold leading-snug">
              {pick(
                language,
                `Multiple places for "${query}"`,
                `"${query}" नाम की कई जगहें मिलीं`
              )}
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

        <p
          className="mb-3 text-xs font-medium"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {pick(
            language,
            'Tap a village/place or say its number (1, 2, 3) or district name.',
            'किसी गाँव/जगह को चुनें या उसका नंबर (1, 2, 3) या ज़िले का नाम बोलें।'
          )}
        </p>

        {MAPS_API_KEY && candidates.length > 0 && (
          <div className="mb-3 h-52 w-full overflow-hidden rounded-2xl border border-black/10 dark:border-white/10">
            <GoogleMap
              defaultCenter={defaultCenter}
              defaultZoom={userCoords ? 9 : 7}
              gestureHandling="greedy"
              disableDefaultUI={false}
              mapId="DEMO_MAP_ID"
              internalUsageAttributionIds={['gmp_mcp_codeassist_v1_aistudio']}
              style={{ width: '100%', height: '100%' }}
            >
              {userCoords && (
                <AdvancedMarker position={userCoords} title={pick(language, 'Your Location', 'आपकी लोकेशन')}>
                  <Pin background="#0284c7" borderColor="#ffffff" glyphColor="#ffffff" />
                </AdvancedMarker>
              )}
              {candidates.map((place, index) => (
                <AdvancedMarker
                  key={place.id}
                  position={{ lat: place.lat, lng: place.lng }}
                  title={place.displayName}
                  onClick={() => onSelectPlace(place)}
                >
                  <Pin
                    background="#0f766e"
                    borderColor="#ffffff"
                    glyphColor="#ffffff"
                    glyphText={String(index + 1)}
                  />
                </AdvancedMarker>
              ))}
            </GoogleMap>
          </div>
        )}

        <div className="flex max-h-[38vh] flex-col gap-2 overflow-y-auto pb-1">
          {candidates.map((place, index) => {
            const safeUrl = InputSanitizer.sanitizeActionHref(place.navigationUrl);
            const distText = formatDistanceLabel(place.distanceKm, language);
            const areaText = extractShortArea(place.formattedAddress, place.displayName);
            return (
              <div
                key={place.id}
                className="flex items-center justify-between gap-3 rounded-2xl p-3"
                style={{
                  backgroundColor: 'color-mix(in srgb, var(--md-surface-variant) 55%, transparent)',
                }}
              >
                <div className="flex min-w-0 flex-1 items-start gap-2.5">
                  <span
                    className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-bold"
                    style={{
                      backgroundColor: 'var(--md-primary)',
                      color: 'var(--md-on-primary)',
                    }}
                  >
                    {index + 1}
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="truncate text-sm font-semibold">{place.displayName}</div>
                    <div
                      className="text-xs leading-snug"
                      style={{ color: 'var(--md-on-surface-variant)' }}
                    >
                      {place.formattedAddress || areaText}
                    </div>
                    {distText && (
                      <div
                        className="mt-0.5 text-xs font-semibold"
                        style={{ color: 'var(--md-primary)' }}
                      >
                        {distText}
                      </div>
                    )}
                  </div>
                </div>
                {safeUrl && (
                  <a
                    href={safeUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    onClick={() => onSelectPlace(place)}
                    className="inline-flex shrink-0 items-center gap-1 rounded-full px-3 py-1.5 text-xs font-semibold transition-opacity hover:opacity-90"
                    style={{
                      backgroundColor: 'var(--md-primary)',
                      color: 'var(--md-on-primary)',
                    }}
                  >
                    <Navigation className="h-3.5 w-3.5" />
                    <span>{pick(language, 'Go', 'चलें')}</span>
                  </a>
                )}
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
