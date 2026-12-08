import { describe, it, expect, vi } from 'vitest';
import * as fs from 'fs';
import * as path from 'path';
import * as React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';

vi.mock('next/link', () => ({
  default: ({ href, children, ...props }: { href: string; children: React.ReactNode }) =>
    React.createElement('a', { href, ...props }, children),
}));

import { ShowcaseDishCard } from '../ShowcaseDishCard';
import { ShowcaseHeader } from '../ShowcaseHeader';
import { type CustomerDish } from '../../../../lib/customer-menu-data';

describe('Guest Menu Showcase (/menu) — Isolation & Rendering', () => {
  const menuDir = path.resolve(__dirname, '..');
  const pageSource = fs.readFileSync(path.join(menuDir, 'page.tsx'), 'utf8');
  const headerSource = fs.readFileSync(path.join(menuDir, 'ShowcaseHeader.tsx'), 'utf8');
  const cardSource = fs.readFileSync(path.join(menuDir, 'ShowcaseDishCard.tsx'), 'utf8');
  const carouselSource = fs.readFileSync(
    path.join(menuDir, 'ShowcaseCategoryCarousel.tsx'),
    'utf8',
  );
  const combinedSource = `${pageSource}\n${headerSource}\n${cardSource}\n${carouselSource}`;

  it('does not import any table-ordering hooks, stores, or sheets', () => {
    const forbiddenTokens = [
      'useTableSessionGuard',
      'useCartStore',
      'DishDetailSheet',
      'CallStaffSheet',
      'CustomerBottomNav',
      'connectSharedCart',
    ];
    for (const token of forbiddenTokens) {
      expect(combinedSource).not.toContain(token);
    }
  });

  it('calls public dishes API with isAvailable=true and matches homepage theme tokens', () => {
    expect(pageSource).toContain('getPublicDishes({ isAvailable: true })');
    expect(combinedSource).toContain('#F5F2EA');
    expect(combinedSource).toContain('#141210');
    expect(combinedSource).toContain('#8C1D2C');
    expect(pageSource).toContain('font-sans');
    expect(pageSource).toContain('href="/#contact"');
    expect(headerSource).toContain('href="/#contact"');
    expect(headerSource).toContain('Đặt bàn');
  });

  it('renders ShowcaseDishCard with price, image, and leaves description blank when missing', () => {
    const dishWithoutDesc: CustomerDish = {
      id: 'dish-1',
      name: 'Nem Rán Hà Nội',
      description: '',
      price: 85000,
      category: 'APPETIZER',
      subCategory: 'APPETIZER',
      imageUrl: '',
      isAvailable: true,
    };

    const html = renderToStaticMarkup(
      React.createElement(ShowcaseDishCard, { dish: dishWithoutDesc }),
    );
    expect(html).toContain('Nem Rán Hà Nội');
    expect(html).toContain('85.000');
    expect(html).toContain('data:image/svg+xml;utf8,');
    expect(html).toContain('Phố Cổ Dine');
    expect(html).not.toContain('<p');
    expect(html).not.toContain('Thêm');
  });

  it('renders ShowcaseDishCard description when provided', () => {
    const dishWithDesc: CustomerDish = {
      id: 'dish-2',
      name: 'Bún Chả Phố Cổ',
      description: 'Thịt nướng than hoa thơm lừng ăn kèm bún tươi.',
      price: 75000,
      category: 'MAIN',
      subCategory: 'MAIN',
      imageUrl: '/images/dishes/d4.jpg',
      isAvailable: true,
    };

    const html = renderToStaticMarkup(
      React.createElement(ShowcaseDishCard, { dish: dishWithDesc }),
    );
    expect(html).toContain('Bún Chả Phố Cổ');
    expect(html).toContain('Thịt nướng than hoa thơm lừng ăn kèm bún tươi.');
    expect(html).toContain('/images/dishes/d4.jpg');
  });

  it('renders ShowcaseHeader with homepage nav links and Đặt bàn CTA to /#contact', () => {
    const html = renderToStaticMarkup(React.createElement(ShowcaseHeader));
    expect(html).toContain('Phố Cổ');
    expect(html).toContain('Trang chủ');
    expect(html).toContain('Thực đơn');
    expect(html).toContain('Đặt bàn');
    expect(html).toContain('href="/#contact"');
  });

  it('confirms ordering page moved to /order and QR redirects point to /order', () => {
    const customerDir = path.resolve(menuDir, '..');
    const orderPageSource = fs.readFileSync(path.join(customerDir, 'order/page.tsx'), 'utf8');
    const qrPageSource = fs.readFileSync(path.join(customerDir, 'qr/[tableId]/page.tsx'), 'utf8');

    expect(orderPageSource).toContain('useTableSessionGuard');
    expect(qrPageSource).toContain("router.push('/order')");
    expect(qrPageSource).not.toContain("router.push('/menu')");
  });

  it('implements single horizontal snap carousel without category tabs/headers and hover/tap/focus overlay', () => {
    expect(pageSource).not.toContain('role="tablist"');
    expect(carouselSource).toContain('snap-x snap-mandatory');
    expect(carouselSource).toContain('snap-center');
    expect(carouselSource).toContain('ArrowLeft');
    expect(carouselSource).toContain('ArrowRight');
    expect(cardSource).toContain('opacity-0');
    expect(cardSource).toContain('group-hover:opacity-100');
    expect(cardSource).toContain('group-focus-within:opacity-100');
    expect(cardSource).toContain('transition-[transform,opacity]');
    expect(cardSource).toContain('scale-[1.06]');
    expect(cardSource).toContain('scale-[0.96]');
    expect(cardSource).toContain('motion-reduce:transition-none');
  });
});
