import { describe, expect, it } from 'vitest';
import { MAX_IMAGE_SIZE_BYTES, validateImageFile } from '../storageService';
import { DEMO_ROUTE_PREFIXES, isDemoRoutePath } from '../../middleware';

describe('storageService validation & (demo) route guard', () => {
  it('validates allowed image mime types and 5MB size limit', () => {
    const okJpg = new File([new Uint8Array(1024)], 'receipt.jpg', { type: 'image/jpeg' });
    const okWebp = new File([new Uint8Array(2048)], 'receipt.webp', { type: 'image/webp' });
    const badPdf = new File([new Uint8Array(1024)], 'invoice.pdf', { type: 'application/pdf' });
    const tooLarge = new File([new Uint8Array(MAX_IMAGE_SIZE_BYTES + 1)], 'big.png', {
      type: 'image/png',
    });

    expect(validateImageFile(okJpg)).toBeNull();
    expect(validateImageFile(okWebp)).toBeNull();
    expect(validateImageFile(badPdf)).toContain('hình ảnh hợp lệ');
    expect(validateImageFile(tooLarge)).toContain('5MB');
  });

  it('detects all (demo) route prefixes and never blocks production routes', () => {
    for (const prefix of DEMO_ROUTE_PREFIXES) {
      expect(isDemoRoutePath(prefix)).toBe(true);
      expect(isDemoRoutePath(`${prefix}/sub`)).toBe(true);
    }

    expect(isDemoRoutePath('/')).toBe(false);
    expect(isDemoRoutePath('/pos')).toBe(false);
    expect(isDemoRoutePath('/pos/shift')).toBe(false);
    expect(isDemoRoutePath('/cash')).toBe(false);
    expect(isDemoRoutePath('/kds')).toBe(false);
    expect(isDemoRoutePath('/menu')).toBe(false);
    expect(isDemoRoutePath('/staff')).toBe(false);
  });
});
