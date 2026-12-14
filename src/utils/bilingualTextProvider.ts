import { AssistantLanguage, NetworkState } from '../domain/models';

export function pick(language: AssistantLanguage, english: string, hindi: string): string {
  return language === 'ENGLISH' ? english : hindi;
}

export function networkStatusMessage(language: AssistantLanguage, state: NetworkState): string {
  if (state.hasInternet && state.isWifi) {
    return pick(
      language,
      'Internet is connected via Wi-Fi.',
      'इंटरनेट वाई-फाई से जुड़ा हुआ है।'
    );
  }
  if (state.hasInternet && state.isMobileData) {
    return pick(
      language,
      'Internet is connected via mobile data.',
      'इंटरनेट मोबाइल डेटा से जुड़ा हुआ है।'
    );
  }
  if (state.hasInternet) {
    return pick(
      language,
      'Internet is connected.',
      'इंटरनेट जुड़ा हुआ है।'
    );
  }
  if (state.isConnected && !state.hasInternet) {
    return pick(
      language,
      'Network is connected, but internet access is currently unavailable.',
      'नेटवर्क जुड़ा है, लेकिन अभी इंटरनेट उपलब्ध नहीं है।'
    );
  }
  return pick(
    language,
    'You are currently offline. Local commands like calling, contacts, and opening apps still work.',
    'अभी इंटरनेट बंद है। कॉलिंग, कॉन्टैक्ट्स और ऐप खोलने जैसे ऑफ़लाइन काम अभी भी चलेंगे।'
  );
}
