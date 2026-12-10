import type { Map as MapLibreMap } from './mapgl';

/**
 * Place names in the reader's language where the map knows them (name:nl, name:en), else the Latin spelling,
 * else the local name, as the Android app does (dutchLabels). Without it a share link showed "Spain" and city
 * names in Arabic script under the Latin ones. Only the base map's own labels are touched.
 */
export function localLabels(map: MapLibreMap, lang: string): void {
  let layers: { id: string; type: string; layout?: Record<string, unknown> }[] | undefined;
  try {
    layers = map.getStyle()?.layers as typeof layers;
  } catch {
    return; // not loaded yet: the style's own load calls this again
  }
  const field = ['coalesce', ['get', `name:${lang}`], ['get', 'name:latin'], ['get', 'name']];
  for (const layer of layers ?? []) {
    if (layer.type !== 'symbol') continue;
    const now = map.getLayoutProperty(layer.id, 'text-field');
    if (now === undefined || !JSON.stringify(now).includes('name')) continue;
    map.setLayoutProperty(layer.id, 'text-field', field);
  }
}
