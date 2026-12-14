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

export async function executeCommand(params: {
  rawText: string;
  preferredLanguage: AssistantLanguage;
  aiBackendUrl: string;
  networkState: NetworkState;
  permissions: PermissionStatusSnapshot;
}): Promise<{ command: VoiceCommand; result: CommandExecutionResult }> {
  const { rawText, preferredLanguage, aiBackendUrl, networkState, permissions } = params;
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
          promptMessage: pick(
            language,
            `Ready to call ${normalized}. Please confirm.`,
            `${normalized} पर कॉल करने के लिए तैयार हूँ। कृपया पुष्टि करें।`
          ),
        };
        break;
      }

      const query = intent.contactQuery.trim();
      if (!query) {
        result = {
          type: 'Failure',
          message: pick(
            language,
            'Please say the contact name or phone number you want to call.',
            'कृपया बताएं कि आप किसे या किस नंबर पर कॉल करना चाहते हैं।'
          ),
          isOffline: true,
        };
        break;
      }

      if (!/[a-zA-Z\u0900-\u097F]/.test(query) && /\d/.test(query)) {
        result = {
          type: 'Failure',
          message: pick(
            language,
            `The phone number ${query} is incomplete or invalid.`,
            `फ़ोन नंबर ${query} अधूरा या अमान्य है।`
          ),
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
            `Contacts permission is needed to find ${query} on your device.`,
            `आपके डिवाइस में ${query} को खोजने के लिए कॉन्टैक्ट्स की अनुमति आवश्यक है।`
          ),
        };
        break;
      }

      const matches = searchResult.contacts;
      if (matches.length === 0) {
        result = {
          type: 'Failure',
          message: pick(
            language,
            `No contact found matching ${query}.`,
            `${query} नाम का कोई कॉन्टैक्ट नहीं मिला।`
          ),
          isOffline: true,
        };
      } else if (matches.length > 1 || matches[0].phoneNumbers.length > 1) {
        result = {
          type: 'NeedsContactSelection',
          query,
          matches,
          promptMessage: pick(
            language,
            `I found multiple matching contacts or numbers for ${query}. Please select one.`,
            `${query} के लिए एक से अधिक कॉन्टैक्ट या नंबर मिले हैं। कृपया एक चुनें।`
          ),
        };
      } else {
        const contact = matches[0];
        const number = contact.phoneNumbers[0]?.number ?? '';
        if (!PhoneNumberValidator.isValid(number)) {
          result = {
            type: 'Failure',
            message: pick(
              language,
              `${contact.displayName} does not have a valid phone number.`,
              `${contact.displayName} का फ़ोन नंबर मान्य नहीं है।`
            ),
            isOffline: true,
          };
        } else {
          result = {
            type: 'NeedsCallConfirmation',
            request: {
              displayName: contact.displayName,
              phoneNumber: PhoneNumberValidator.normalize(number),
              hasCallPermission: permissions.callPhoneGranted,
            },
            promptMessage: pick(
              language,
              `Call ${contact.displayName} at ${number}?`,
              `क्या ${contact.displayName} को ${number} पर कॉल करें?`
            ),
          };
        }
      }
      break;
    }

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

    case 'WebSearch':
    case 'OpenUrl':
      if (!networkState.hasInternet) {
        result = {
          type: 'OfflineUnsupported',
          message: pick(
            language,
            'You are offline. Web search and opening links require an internet connection.',
            'अभी इंटरनेट बंद है। वेब सर्च और लिंक खोलने के लिए इंटरनेट कनेक्शन आवश्यक है।'
          ),
        };
      } else {
        result = OfflineCommandRepository.executeWebIntent(intent, language);
      }
      break;

    case 'AskAI':
      if (!networkState.hasInternet) {
        result = {
          type: 'OfflineUnsupported',
          message: pick(
            language,
            'You are offline, so online AI assistance is unavailable. You can still call contacts, open apps, or check settings.',
            'अभी इंटरनेट उपलब्ध नहीं है, इसलिए ऑनलाइन AI सहायता बंद है। आप अभी भी कॉल, कॉन्टैक्ट्स और ऐप खोलने जैसे ऑफ़लाइन काम कर सकते हैं।'
          ),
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
        message: pick(
          language,
          'I did not catch a command. Please try speaking again.',
          'मुझे कोई कमांड समझ नहीं आया। कृपया दोबारा बोलें।'
        ),
        isOffline: true,
      };
      break;
  }

  return { command, result };
}
