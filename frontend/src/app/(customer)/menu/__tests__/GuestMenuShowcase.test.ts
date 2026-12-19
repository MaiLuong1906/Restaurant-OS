import { describe, it, expect, vi } from 'vitest';
import * as fs from 'fs';
import * as path from 'path';
import * as React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';

vi.mock('next/link', () => ({
  default: ({ href, children, ...props }: { href: string; children: React.ReactNode }) =>
    React.createElement('a', { href, ...props }, children),
}));

import { ShowcaseStage } from '../ShowcaseStage';
import { ShowcaseListView } from '../ShowcaseListView';
import { ShowcaseHeader } from '../ShowcaseHeader';
import type { CustomerDish } from '../../../../lib/customer-menu-data';

describe('Guest Menu Showcase v2 (/menu) — Stage, List, Isolation & No Prices', () => {
  const menuDir = path.resolve(__dirname, '..');
  const pageSource = fs.readFileSync(path.join(menuDir, 'page.tsx'), 'utf8');
  const headerSource = fs.readFileSync(path.join(menuDir, 'ShowcaseHeader.tsx'), 'utf8');
  const stageSource = fs.readFileSync(path.join(menuDir, 'ShowcaseStage.tsx'), 'utf8');
  const listSource = fs.readFileSync(path.join(menuDir, 'ShowcaseListView.tsx'), 'utf8');
  const combinedSource = `${pageSource}\n${headerSource}\n${stageSource}\n${listSource}`;

  const sampleDishes: CustomerDish[] = [
    {
      id: 'dish-1',
      name: 'Nem Lụi Nướng Sả',
      description: 'Set 5 xiên nem lụi nướng sả, bánh tráng và tương chấm đậu phộng',
      price: 85000,
      category: 'APPETIZER',
      subCategory: 'APPETIZER',
      imageUrl: 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/nem-lui-nuong-sa.webp',
      isAvailable: true,
    },
    {
      id: 'dish-2',
      name: 'Bún Chả Hà Nội',
      description: '',
      price: 75000,
      category: 'MAIN',
      subCategory: 'MAIN',
      imageUrl: 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/bun-cha-ha-noi.webp',
      isAvailable: true,
    },
  ];

  it('does not import any table-ordering hooks, stores, sheets, or price formatters', () => {
    const forbiddenTokens = [
      'useTableSessionGuard',
      'useCartStore',
      'DishDetailSheet',
      'CallStaffSheet',
      'CustomerBottomNav',
      'connectSharedCart',
      'formatVnd',
      'FALLBACK_DISH_IMAGE',
    ];
    for (const token of forbiddenTokens) {
      expect(combinedSource).not.toContain(token);
    }
  });

  it('uses dark #120b08 theme, filters real images, and has balanced reservation scene', () => {
    expect(pageSource).toContain('getPublicDishes({ isAvailable: true })');
    expect(pageSource).toContain('#120b08');
    expect(pageSource).toContain('desktop-05-noi-that-nha-hang.webp');
    expect(pageSource).toContain('[text-wrap:balance]');
    expect(pageSource).toContain('href="/#contact"');
    expect(headerSource).toContain('Đặt bàn');
  });

  it('renders ShowcaseStage with always-visible captions, controls, and zero prices', () => {
    const html = renderToStaticMarkup(
      React.createElement(ShowcaseStage, { dishes: sampleDishes }),
    );
    expect(html).toContain('Nem Lụi Nướng Sả');
    expect(html).toContain('Set 5 xiên nem lụi nướng sả');
    expect(html).toContain('https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/nem-lui-nuong-sa.webp');
    expect(html).toContain('aria-live="polite"');
    expect(html).toContain('role="progressbar"');
    expect(html).not.toContain('85.000');
    expect(html).not.toContain('75.000');
    expect(html).not.toContain('Phố Cổ Dine');
  });

  it('renders ShowcaseListView with search and zero prices', () => {
    const html = renderToStaticMarkup(
      React.createElement(ShowcaseListView, { dishes: sampleDishes }),
    );
    expect(html).toContain('Nem Lụi Nướng Sả');
    expect(html).toContain('Bún Chả Hà Nội');
    expect(html).toContain('Tìm món ăn theo tên...');
    expect(html).not.toContain('85.000');
    expect(html).not.toContain('75.000');
  });

  it('renders ShowcaseHeader with dark theme and Đặt bàn CTA', () => {
    const html = renderToStaticMarkup(React.createElement(ShowcaseHeader));
    expect(html).toContain('Phố Cổ');
    expect(html).toContain('Đặt bàn');
    expect(html).toContain('href="/#contact"');
  });

  it('respects prefers-reduced-motion and GPU-only properties in ShowcaseStage', () => {
    expect(stageSource).toContain('prefers-reduced-motion: reduce');
    expect(stageSource).toContain('motion-reduce:');
    expect(stageSource).toContain('requestAnimationFrame');
    expect(stageSource).toContain('IntersectionObserver');
  });

  it('confirms ordering page moved to /order and QR redirects point to /order', () => {
    const customerDir = path.resolve(menuDir, '..');
    const orderPageSource = fs.readFileSync(path.join(customerDir, 'order/page.tsx'), 'utf8');
    const qrPageSource = fs.readFileSync(path.join(customerDir, 'qr/[tableId]/page.tsx'), 'utf8');

    expect(orderPageSource).toContain('useTableSessionGuard');
    expect(qrPageSource).toContain("router.push('/order')");
    expect(qrPageSource).not.toContain("router.push('/menu')");
  });
});
