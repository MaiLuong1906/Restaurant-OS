import { describe, it, expect } from 'vitest';
import {
  homeHrefForRole,
  normalizeLoginIdentifier,
  resolveKdsRedirect,
  resolveSafeRedirect,
} from '../login-helpers';

describe('homeHrefForRole', () => {
  it('chuyển hướng OWNER và MANAGER sang /dashboard', () => {
    expect(homeHrefForRole('OWNER')).toBe('/dashboard');
    expect(homeHrefForRole('MANAGER')).toBe('/dashboard');
  });

  it('chuyển hướng WAITER sang /wait', () => {
    expect(homeHrefForRole('WAITER')).toBe('/wait');
  });

  it('chuyển hướng CHEF sang /chef', () => {
    expect(homeHrefForRole('CHEF')).toBe('/chef');
  });

  it('chuyển hướng CASHIER sang /pos', () => {
    expect(homeHrefForRole('CASHIER')).toBe('/pos');
  });

  it('chuyển hướng STAFF hoặc undefined sang /staff mặc định', () => {
    expect(homeHrefForRole('STAFF')).toBe('/staff');
    expect(homeHrefForRole(undefined)).toBe('/staff');
  });
});

describe('normalizeLoginIdentifier', () => {
  it('loại bỏ khoảng trắng và dấu gạch cho SĐT nhưng giữ nguyên username', () => {
    expect(normalizeLoginIdentifier(' 0912 345 678 ')).toBe('0912345678');
    expect(normalizeLoginIdentifier('0912-345-678')).toBe('0912345678');
    expect(normalizeLoginIdentifier('  admin  ')).toBe('admin');
    expect(normalizeLoginIdentifier('NV001')).toBe('NV001');
  });
});

describe('resolveSafeRedirect & resolveKdsRedirect', () => {
  it('cho phép đường dẫn nội bộ hợp lệ và chặn open redirect', () => {
    expect(resolveSafeRedirect('/inventory', 'MANAGER')).toBe('/inventory');
    expect(resolveSafeRedirect('/pos/floor?zone=1', 'CASHIER')).toBe('/pos/floor?zone=1');
    expect(resolveSafeRedirect('https://evil.com', 'OWNER')).toBe('/dashboard');
    expect(resolveSafeRedirect('//evil.com/phish', 'OWNER')).toBe('/dashboard');
    expect(resolveSafeRedirect('/login', 'OWNER')).toBe('/dashboard');
    expect(resolveSafeRedirect(null, 'WAITER')).toBe('/wait');
  });

  it('resolveKdsRedirect chỉ cho phép route thuộc /kds hoặc /chef', () => {
    expect(resolveKdsRedirect('/kds/stock')).toBe('/kds/stock');
    expect(resolveKdsRedirect('/chef')).toBe('/chef');
    expect(resolveKdsRedirect('/kds/login')).toBe('/kds');
    expect(resolveKdsRedirect('/dashboard')).toBe('/kds');
    expect(resolveKdsRedirect('//evil.com')).toBe('/kds');
  });
});
