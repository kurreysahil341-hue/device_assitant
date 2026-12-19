import {
  AssistantLanguage,
  CommandExecutionResult,
  NetworkState,
  PermissionStatusSnapshot,
  VoiceCommand,
} from '../domain/models';
import { CommandProcessor } from '../domain/commandProcessor';
import {
  ContactRepository,
  OfflineCommandRepository,
  OnlineAIRepository,
} from '../data/repositories';
import { pick } from '../utils/bilingualTextProvider';
import { PhoneNumberValidator } from '../utils/phoneNumberValidator';
import {
  buildGoogleMapsQueryNavigationUrl,
  extractShortArea,
  formatDistanceLabel,
  searchNearbyMatchingPlaces,
} from '../utils/mapsNavigation';

export async function executeCommand(params: {
  rawText: string;
  preferredLanguage: AssistantLanguage;
  aiBackendUrl: string;
  networkState: NetworkState;
  permissions: PermissionStatusSnapshot;
  placesLib?: google.maps.PlacesLibrary | null;
}): Promise<{ command: VoiceCommand; result: CommandExecutionResult }> {
  const { rawText, preferredLanguage, aiBackendUrl, networkState, permissions, placesLib } = params;
  const command = CommandProcessor.process(rawText, preferredLanguage);
  const { intent, language } = command;

  let result: CommandExecutionResult;

  switch (intent.type) {
    case 'CallContact': {
      if (intent.directNumber !== null) {
        const normalized = PhoneNumberValidator.normalize(intent.directNumber);
        if (!PhoneNumberValidator.isValid(normalized)) {
          result = {
            type: 'Failure',
            message: pick(
              language,
              'That phone number does not appear valid.',
              'यह फ़ोन नंबर मान्य नहीं लग रहा है।'
            ),
            isOffline: true,
          };
          break;
        }
        result = {
          type: 'NeedsCallConfirmation',
          request: {
            displayName: null,
            phoneNumber: normalized,
            hasCallPermission: permissions.callPhoneGranted,
          },
          promptMessage: pick(language, `Call ${normalized}?`, `${normalized} को कॉल करूँ?`),
        };
        break;
      }

      const query = intent.contactQuery.trim();
      if (!query) {
        result = {
          type: 'Failure',
          message: pick(language, 'Say a contact or number.', 'नाम या नंबर बोलें।'),
          isOffline: true,
        };
        break;
      }

      if (!/[a-zA-Z\u0900-\u097F]/.test(query) && /\d/.test(query)) {
        result = {
          type: 'Failure',
          message: pick(language, 'Invalid phone number.', 'नंबर गलत है।'),
          isOffline: true,
        };
        break;
      }

      const searchResult = ContactRepository.searchContacts(
        query,
        permissions.readContactsGranted
      );
      if (searchResult.status === 'PermissionDenied') {
        result = {
          type: 'NeedsPermission',
          permission: 'READ_CONTACTS',
          reason: pick(
            language,
            `Allow contacts access for ${query}.`,
            `${query} खोजने के लिए कॉन्टैक्ट अनुमति दें।`
          ),
        };
        break;
      }

      const matches = searchResult.contacts;
      const normQuery = query.toLowerCase().replace(/\s+/g, ' ').trim();
      const exactFullMatches = matches.filter(
        (m) => m.displayName.toLowerCase().replace(/\s+/g, ' ').trim() === normQuery
      );

      if (matches.length === 0) {
        result = {
          type: 'Failure',
          message: pick(language, `${query} not found.`, `${query} नहीं मिला।`),
          isOffline: true,
        };
      } else if (exactFullMatches.length === 1 && exactFullMatches[0].phoneNumbers.length === 1) {
        // Exact saved full name match with single number -> call immediately!
        const contact = exactFullMatches[0];
        const number = contact.phoneNumbers[0]?.number ?? '';
        if (!PhoneNumberValidator.isValid(number)) {
          result = {
            type: 'Failure',
            message: pick(language, 'Invalid number.', 'नंबर गलत है।'),
            isOffline: true,
          };
        } else {
          const normalized = PhoneNumberValidator.normalize(number);
          const telUri = OfflineCommandRepository.buildTelUri(normalized);
          const useDirect = permissions.callPhoneGranted;
          result = {
            type: 'SpokenResponse',
            message: useDirect
              ? pick(
                  language,
                  `Calling ${contact.displayName}.`,
                  `${contact.displayName} को कॉल कर रही हूँ।`
                )
              : pick(
                  language,
                  `Opening dialer for ${contact.displayName}.`,
                  `${contact.displayName} के लिए डायलर खोल रही हूँ।`
                ),
            isOffline: true,
            actionUrl: telUri,
            actionLabel: pick(language, `Dial ${normalized}`, `${normalized} डायल करें`),
          };
        }
      } else if (matches.length > 1 || matches[0].phoneNumbers.length > 1) {
        result = {
          type: 'NeedsContactSelection',
          query,
          matches,
          promptMessage: pick(language, `Which ${query}?`, `कौन सा ${query}?`),
        };
      } else {
        const contact = matches[0];
        const number = contact.phoneNumbers[0]?.number ?? '';
        if (!PhoneNumberValidator.isValid(number)) {
          result = {
            type: 'Failure',
            message: pick(language, 'Invalid number.', 'नंबर गलत है।'),
            isOffline: true,
          };
        } else {
          const isSubstring = contact.displayName
            .toLowerCase()
            .replace(/\s+/g, ' ')
            .includes(normQuery);
          result = {
            type: 'NeedsCallConfirmation',
            request: {
              displayName: contact.displayName,
              phoneNumber: PhoneNumberValidator.normalize(number),
              hasCallPermission: permissions.callPhoneGranted,
            },
            promptMessage: isSubstring
              ? pick(
                  language,
                  `Call ${contact.displayName}?`,
                  `${contact.displayName} को कॉल करूँ?`
                )
              : pick(
                  language,
                  `Did you mean ${contact.displayName}?`,
                  `क्या आपका मतलब ${contact.displayName} है?`
                ),
          };
        }
      }
      break;
    }

    case 'AnswerCall':
      result = OfflineCommandRepository.answerIncomingCall(
        language,
        permissions.answerPhoneCallsGranted
      );
      break;

    case 'RejectCall':
      result = OfflineCommandRepository.rejectIncomingCall(
        language,
        permissions.answerPhoneCallsGranted
      );
      break;

    case 'OpenApp':
      result = OfflineCommandRepository.launchSystemApp(
        intent.target,
        intent.appName,
        language
      );
      break;

    case 'OpenCamera':
      result = OfflineCommandRepository.openCamera(language);
      break;

    case 'OpenSettings':
      result = OfflineCommandRepository.openSettings(language);
      break;

    case 'OpenFiles':
      result = OfflineCommandRepository.openFiles(language);
      break;

    case 'CheckNetworkStatus':
      result = OfflineCommandRepository.checkNetworkStatus(networkState, language);
      break;

    case 'GetTimeDate':
      result = OfflineCommandRepository.getTimeDate(language);
      break;

    case 'GetCreatorInfo':
      result = {
        type: 'SpokenResponse',
        message: pick(
          language,
          'App Nirmata: Sahil Kurrey. I can call contacts, start Google Maps navigation, open apps, check time and internet, and answer online questions.',
          'ऐप निर्माता: Sahil Kurrey। मैं कॉल लगाने, गूगल मैप्स नेविगेशन चालू करने, ऐप्स खोलने, समय और इंटरनेट बताने और ऑनलाइन सवालों के जवाब देने में मदद कर सकती हूँ।'
        ),
        isOffline: true,
      };
      break;

    case 'NavigatePlace': {
      if (!networkState.hasInternet) {
        result = {
          type: 'OfflineUnsupported',
          message: pick(
            language,
            'Internet is needed to search places and start Google Maps navigation.',
            'जगह खोजने और गूगल मैप्स नेविगेशन चालू करने के लिए इंटरनेट ज़रूरी है।'
          ),
        };
        break;
      }

      const lookup = await searchNearbyMatchingPlaces({
        query: intent.query,
        placesLib: placesLib ?? null,
        language,
      });

      if (lookup.status === 'quota') {
        result = {
          type: 'Failure',
          message: pick(
            language,
            'Google Maps quota reached right now. Opening direct navigation link instead.',
            'गूगल मैप्स की सीमा अभी पूरी हो गई है। सीधे नेविगेशन लिंक का उपयोग करें।'
          ),
          isOffline: false,
        };
        break;
      }

      if (lookup.status === 'unavailable' || lookup.status === 'error') {
        const directUrl = buildGoogleMapsQueryNavigationUrl(intent.query);
        result = {
          type: 'SpokenResponse',
          message: pick(
            language,
            `Starting Google Maps navigation to ${intent.query}.`,
            `${intent.query} के लिए गूगल मैप्स नेविगेशन तैयार है।`
          ),
          isOffline: false,
          actionUrl: directUrl,
          actionLabel: pick(language, 'Start Navigation', 'नेविगेशन शुरू करें'),
        };
        break;
      }

      const { candidates, userCoords } = lookup;
      if (candidates.length === 0) {
        result = {
          type: 'Failure',
          message: pick(
            language,
            `Could not find "${intent.query}". Please say the full village or district name.`,
            `"${intent.query}" नहीं मिला। कृपया गाँव या ज़िले का पूरा नाम बोलें।`
          ),
          isOffline: false,
        };
      } else if (candidates.length === 1) {
        const place = candidates[0];
        const area = extractShortArea(place.formattedAddress, place.displayName);
        const dist = formatDistanceLabel(place.distanceKm, language);
        const details = [area, dist].filter(Boolean).join(', ');
        result = {
          type: 'SpokenResponse',
          message: details
            ? pick(
                language,
                `Starting Google Maps navigation to ${place.displayName} (${details}).`,
                `${place.displayName} (${details}) के लिए गूगल मैप्स नेविगेशन चालू कर रही हूँ।`
              )
            : pick(
                language,
                `Starting Google Maps navigation to ${place.displayName}.`,
                `${place.displayName} के लिए गूगल मैप्स नेविगेशन चालू कर रही हूँ।`
              ),
          isOffline: false,
          actionUrl: place.navigationUrl,
          actionLabel: pick(
            language,
            `Navigate to ${place.displayName}`,
            `${place.displayName} का नेविगेशन`
          ),
        };
      } else {
        result = {
          type: 'NeedsPlaceSelection',
          query: intent.query,
          candidates,
          userCoords,
          promptMessage: pick(
            language,
            `Found ${candidates.length} places for "${intent.query}". Which one?`,
            `"${intent.query}" नाम से ${candidates.length} जगहें मिलीं। कौन सी चुनें?`
          ),
        };
      }
      break;
    }

    case 'WebSearch':
    case 'OpenUrl':
      if (!networkState.hasInternet) {
        result = {
          type: 'OfflineUnsupported',
          message: pick(language, 'Offline. Needs internet.', 'इंटरनेट बंद है।'),
        };
      } else {
        result = OfflineCommandRepository.executeWebIntent(intent, language);
      }
      break;

    case 'AskAI':
      if (!networkState.hasInternet) {
        result = {
          type: 'OfflineUnsupported',
          message: pick(language, 'Offline. Local commands work.', 'इंटरनेट नहीं है। ऑफ़लाइन काम चलेंगे।'),
        };
      } else {
        const aiResult = await OnlineAIRepository.askAssistant(
          intent.prompt,
          language,
          aiBackendUrl
        );
        result = aiResult.ok
          ? { type: 'SpokenResponse', message: aiResult.reply, isOffline: false }
          : { type: 'Failure', message: aiResult.userMessage, isOffline: false };
      }
      break;

    case 'Unknown':
      result = {
        type: 'Failure',
        message: pick(language, "Didn't catch that.", 'समझ नहीं आया।'),
        isOffline: true,
      };
      break;
  }

  return { command, result };
}
