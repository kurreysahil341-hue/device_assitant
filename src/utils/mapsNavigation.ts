import { AssistantLanguage, PlaceCandidate, UserCoordinates } from '../domain/models';
import { InputSanitizer } from './inputSanitizer';

export const MAPS_API_KEY = (import.meta.env.VITE_GOOGLE_MAPS_API_KEY ?? '').trim();

const LOCATION_CACHE_TTL_MS = 2 * 60 * 1000;
let cachedCoords: { coords: UserCoordinates; at: number } | null = null;

export function buildGoogleMapsNavigationUrl(lat: number, lng: number): string {
  const safeLat = Number.isFinite(lat) ? lat.toFixed(6) : '0';
  const safeLng = Number.isFinite(lng) ? lng.toFixed(6) : '0';
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(
    `${safeLat},${safeLng}`
  )}&travelmode=driving&dir_action=navigate`;
}

export function buildGoogleMapsQueryNavigationUrl(query: string): string {
  const safeQuery = InputSanitizer.sanitizeQueryParam(query);
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(
    safeQuery
  )}&travelmode=driving&dir_action=navigate`;
}

export function haversineDistanceKm(a: UserCoordinates, b: UserCoordinates): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const R = 6371;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const sinLat = Math.sin(dLat / 2);
  const sinLng = Math.sin(dLng / 2);
  const h =
    sinLat * sinLat +
    Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * sinLng * sinLng;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
}

export function formatDistanceLabel(distanceKm: number | null, language: AssistantLanguage): string {
  if (distanceKm === null || !Number.isFinite(distanceKm)) return '';
  if (distanceKm < 1) {
    const meters = Math.max(50, Math.round((distanceKm * 1000) / 50) * 50);
    return language === 'HINDI' ? `${meters} मी` : `${meters} m`;
  }
  const rounded = distanceKm < 10 ? distanceKm.toFixed(1) : String(Math.round(distanceKm));
  return language === 'HINDI' ? `${rounded} कि.मी.` : `${rounded} km`;
}

export function extractShortArea(formattedAddress: string, displayName: string): string {
  if (!formattedAddress) return '';
  const parts = formattedAddress
    .split(',')
    .map((p) => p.trim())
    .filter(Boolean)
    .filter((p) => p.toLowerCase() !== 'india' && p.toLowerCase() !== displayName.trim().toLowerCase());
  return parts.slice(0, 2).join(', ');
}

export function isMapsQuotaError(err: unknown): boolean {
  const raw =
    err instanceof Error
      ? `${err.name} ${err.message}`
      : typeof err === 'object' && err !== null
        ? JSON.stringify(err)
        : String(err ?? '');
  return (
    raw.includes('RESOURCE_EXHAUSTED') ||
    raw.includes('OVER_QUERY_LIMIT') ||
    raw.includes('OverQuotaMapError') ||
    raw.includes('QuotaExceededError') ||
    /\b429\b/.test(raw)
  );
}

export async function getCurrentUserLocation(timeoutMs = 7000): Promise<UserCoordinates | null> {
  if (cachedCoords && Date.now() - cachedCoords.at < LOCATION_CACHE_TTL_MS) {
    return cachedCoords.coords;
  }
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    return null;
  }
  return new Promise<UserCoordinates | null>((resolve) => {
    let settled = false;
    const finish = (coords: UserCoordinates | null) => {
      if (settled) return;
      settled = true;
      resolve(coords);
    };
    const timer = window.setTimeout(() => finish(null), timeoutMs);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        window.clearTimeout(timer);
        const coords: UserCoordinates = {
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
        };
        if (Number.isFinite(coords.lat) && Number.isFinite(coords.lng)) {
          cachedCoords = { coords, at: Date.now() };
          finish(coords);
        } else {
          finish(null);
        }
      },
      () => {
        window.clearTimeout(timer);
        finish(null);
      },
      {
        enableHighAccuracy: false,
        timeout: timeoutMs,
        maximumAge: LOCATION_CACHE_TTL_MS,
      }
    );
  });
}

export type PlaceLookupResult =
  | { status: 'ok'; candidates: PlaceCandidate[]; userCoords: UserCoordinates | null }
  | { status: 'quota' }
  | { status: 'unavailable' }
  | { status: 'error' };

export async function searchNearbyMatchingPlaces(params: {
  query: string;
  placesLib: google.maps.PlacesLibrary | null;
  language: AssistantLanguage;
}): Promise<PlaceLookupResult> {
  const { query, placesLib, language } = params;
  const cleanQuery = InputSanitizer.sanitizeQueryParam(query);
  if (!cleanQuery) {
    return { status: 'ok', candidates: [], userCoords: null };
  }

  const userCoords = await getCurrentUserLocation();

  if (!placesLib || !MAPS_API_KEY) {
    return { status: 'unavailable' };
  }

  try {
    const request: google.maps.places.SearchByTextRequest = {
      textQuery: cleanQuery,
      fields: ['id', 'displayName', 'formattedAddress', 'location'],
      language: language === 'HINDI' ? 'hi' : 'en',
      region: 'IN',
      maxResultCount: 5,
    };

    if (userCoords) {
      request.locationBias = {
        center: userCoords,
        radius: 50000,
      };
    }

    const { places } = await placesLib.Place.searchByText(request);
    if (!places || places.length === 0) {
      return { status: 'ok', candidates: [], userCoords };
    }

    const seen = new Set<string>();
    const candidates: PlaceCandidate[] = [];

    for (const place of places) {
      const loc = place.location;
      if (!loc) continue;
      const lat = typeof loc.lat === 'function' ? loc.lat() : Number(loc.lat);
      const lng = typeof loc.lng === 'function' ? loc.lng() : Number(loc.lng);
      if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue;

      const displayName = InputSanitizer.sanitizeQueryParam(place.displayName || cleanQuery);
      const formattedAddress = InputSanitizer.sanitizeCommandText(place.formattedAddress || '');
      const id = place.id || `${lat.toFixed(5)},${lng.toFixed(5)}`;
      const dedupeKey = `${id}|${displayName.toLowerCase()}|${formattedAddress.toLowerCase()}`;
      if (seen.has(dedupeKey)) continue;
      seen.add(dedupeKey);

      const distanceKm = userCoords ? haversineDistanceKm(userCoords, { lat, lng }) : null;
      candidates.push({
        id,
        displayName,
        formattedAddress,
        lat,
        lng,
        distanceKm,
        navigationUrl: buildGoogleMapsNavigationUrl(lat, lng),
      });
    }

    // Sort nearest village/place first when GPS is available
    candidates.sort((a, b) => {
      if (a.distanceKm === null && b.distanceKm === null) return 0;
      if (a.distanceKm === null) return 1;
      if (b.distanceKm === null) return -1;
      return a.distanceKm - b.distanceKm;
    });

    return { status: 'ok', candidates, userCoords };
  } catch (err) {
    if (isMapsQuotaError(err)) {
      window.dispatchEvent(new CustomEvent('gmp-quota-exceeded'));
      return { status: 'quota' };
    }
    return { status: 'error' };
  }
}
