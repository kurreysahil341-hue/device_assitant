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
      if (matches.length === 0) {
        result = {
          type: 'Failure',
          message: pick(language, `${query} not found.`, `${query} नहीं मिला।`),
          isOffline: true,
        };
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
          result = {
            type: 'NeedsCallConfirmation',
            request: {
              displayName: contact.displayName,
              phoneNumber: PhoneNumberValidator.normalize(number),
              hasCallPermission: permissions.callPhoneGranted,
            },
            promptMessage: pick(
              language,
              `Call ${contact.displayName}?`,
              `${contact.displayName} को कॉल करूँ?`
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
