import { AssistantLanguage, NetworkState } from '../domain/models';

export function pick(language: AssistantLanguage, english: string, hindi: string): string {
  return language === 'ENGLISH' ? english : hindi;
}

export function networkStatusMessage(language: AssistantLanguage, state: NetworkState): string {
  if (state.hasInternet && state.isWifi) {
    return pick(language, 'Online, Wi-Fi.', 'ऑनलाइन, वाई-फाई।');
  }
  if (state.hasInternet && state.isMobileData) {
    return pick(language, 'Online, mobile data.', 'ऑनलाइन, मोबाइल डेटा।');
  }
  if (state.hasInternet) {
    return pick(language, 'Online.', 'ऑनलाइन।');
  }
  if (state.isConnected && !state.hasInternet) {
    return pick(language, 'Connected, no internet.', 'नेटवर्क है, इंटरनेट नहीं।');
  }
  return pick(
    language,
    'Offline. Calls & apps work.',
    'ऑफ़लाइन। कॉल और ऐप्स चलेंगे।'
  );
}
