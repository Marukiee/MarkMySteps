import { imageTypeOf } from './image-type';

describe('imageTypeOf', () => {
  it.each([
    ['png', Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0]), 'image/png'],
    ['jpeg', Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0]), 'image/jpeg'],
    ['webp', Buffer.from('RIFF\0\0\0\0WEBPVP8 '), 'image/webp'],
    ['gif', Buffer.from('GIF89a\0\0'), 'image/gif'],
  ])('knows a %s by its first bytes', (_name, bytes, mime) => {
    expect(imageTypeOf(bytes)).toBe(mime);
  });

  it('refuses an SVG, which can carry script, whatever the upload claimed', () => {
    expect(imageTypeOf(Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"><script/></svg>'))).toBeNull();
  });

  it('refuses something too short to be an image', () => {
    expect(imageTypeOf(Buffer.from([0xff]))).toBeNull();
  });
});
