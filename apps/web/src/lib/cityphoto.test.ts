import { describe, expect, it } from 'vitest';
import { isPhoto } from './cityphoto';

describe('isPhoto', () => {
  it('keeps a photo of the place', () => {
    expect(isPhoto('https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Granada_Alhambra.jpg/320px-Granada_Alhambra.jpg')).toBe(true);
  });

  it('drops a locator map, a drawing or a coat of arms', () => {
    expect(isPhoto('https://upload.wikimedia.org/wikipedia/commons/thumb/1/12/Monachil_location.svg/320px-Monachil_location.svg.png')).toBe(false);
    expect(isPhoto('https://upload.wikimedia.org/wikipedia/commons/9/9a/Mapa_municipal_de_Monachil.png')).toBe(false);
    expect(isPhoto('https://upload.wikimedia.org/wikipedia/commons/3/3f/Escudo_de_Monachil.png')).toBe(false);
  });
});
