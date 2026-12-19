'use client';

import * as React from 'react';
import Link from 'next/link';
import { RefreshCw, Film, LayoutGrid, UtensilsCrossed } from 'lucide-react';
import { customerMenuService } from '@/services/customerMenuService';
import type { CustomerDish } from '@/lib/customer-menu-data';
import { GuestFooter } from '@/components/guest/GuestFooter';
import { ShowcaseHeader } from './ShowcaseHeader';
import { ShowcaseStage } from './ShowcaseStage';
import { ShowcaseListView } from './ShowcaseListView';

type ShowcaseMode = 'stage' | 'list';

const CATEGORY_ORDER: Record<string, number> = {
  APPETIZER: 0,
  MAIN: 1,
  SOUP: 2,
  DESSERT: 3,
  DRINK: 4,
};

function hasRealImage(dish: CustomerDish): boolean {
  const url = dish.imageUrl?.trim() ?? '';
  return url.length > 0 && !url.startsWith('data:image/svg+xml');
}

export default function GuestMenuShowcasePage() {
  const [dishes, setDishes] = React.useState<CustomerDish[]>([]);
  const [loading, setLoading] = React.useState<boolean>(true);
  const [error, setError] = React.useState<string | null>(null);
  const [mode, setMode] = React.useState<ShowcaseMode>('stage');

  const loadDishes = React.useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await customerMenuService.getPublicDishes({ isAvailable: true });
      const valid = data
        .filter((d) => d.isAvailable !== false && hasRealImage(d))
        .sort((a, b) => {
          const oa = CATEGORY_ORDER[a.subCategory || 'MAIN'] ?? 99;
          const ob = CATEGORY_ORDER[b.subCategory || 'MAIN'] ?? 99;
          return oa - ob;
        });
      setDishes(valid);
    } catch (err) {
      const message =
        err instanceof Error && err.message
          ? err.message
          : 'Không thể tải thực đơn lúc này. Vui lòng thử lại.';
      setError(message);
    } finally {
      setLoading(false);
    }
  }, []);

  React.useEffect(() => {
    loadDishes();
  }, [loadDishes]);

  return (
    <div className="min-h-screen overflow-x-hidden bg-[#120b08] text-[#F5F2EA] font-sans antialiased selection:bg-[#8C1D2C] selection:text-white flex flex-col">
      <ShowcaseHeader />

      <main className="flex-1 pt-16">
        {/* Compact Mode Switcher (Trình chiếu / Danh sách) */}
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-6 flex items-center justify-between gap-4">
          <div className="text-xs font-semibold uppercase tracking-[0.2em] text-[#F5F2EA]/70">
            Thực Đơn Phố Cổ
          </div>

          <div
            role="group"
            aria-label="Chế độ hiển thị thực đơn"
            className="inline-flex rounded-full bg-[#1c120e] border border-[#F5F2EA]/15 p-1"
          >
            <button
              type="button"
              onClick={() => setMode('stage')}
              aria-pressed={mode === 'stage'}
              className={`min-h-[36px] px-3.5 rounded-full text-xs font-semibold inline-flex items-center gap-1.5 transition-colors ${
                mode === 'stage'
                  ? 'bg-[#8C1D2C] text-[#F5F2EA]'
                  : 'text-[#F5F2EA]/75 hover:text-[#F5F2EA]'
              }`}
            >
              <Film className="w-3.5 h-3.5" />
              <span>Trình chiếu</span>
            </button>
            <button
              type="button"
              onClick={() => setMode('list')}
              aria-pressed={mode === 'list'}
              className={`min-h-[36px] px-3.5 rounded-full text-xs font-semibold inline-flex items-center gap-1.5 transition-colors ${
                mode === 'list'
                  ? 'bg-[#8C1D2C] text-[#F5F2EA]'
                  : 'text-[#F5F2EA]/75 hover:text-[#F5F2EA]'
              }`}
            >
              <LayoutGrid className="w-3.5 h-3.5" />
              <span>Danh sách</span>
            </button>
          </div>
        </div>

        {/* Loading State */}
        {loading && (
          <div
            aria-busy="true"
            aria-label="Đang tải thực đơn"
            className="min-h-[70vh] flex items-center justify-center px-4"
          >
            <div className="w-[clamp(230px,26vw,360px)] aspect-[3/4] rounded-[22px] bg-[#1c120e] border border-[#F5F2EA]/10 animate-pulse" />
          </div>
        )}

        {/* Error State */}
        {!loading && error && (
          <div
            role="alert"
            className="max-w-md mx-auto my-20 bg-[#1c120e] border border-[#F5F2EA]/15 rounded-2xl p-8 text-center space-y-4"
          >
            <p className="text-base font-bold text-[#F5F2EA]">
              Không thể tải thực đơn
            </p>
            <p className="text-sm text-[#F5F2EA]/75">{error}</p>
            <button
              type="button"
              onClick={loadDishes}
              className="inline-flex items-center justify-center gap-2 min-h-[48px] px-6 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors"
            >
              <RefreshCw className="w-4 h-4" />
              <span>Thử lại</span>
            </button>
          </div>
        )}

        {/* Empty State */}
        {!loading && !error && dishes.length === 0 && (
          <div className="max-w-md mx-auto my-20 bg-[#1c120e] border border-[#F5F2EA]/15 rounded-2xl p-8 text-center space-y-4">
            <div className="w-12 h-12 mx-auto rounded-full bg-[#8C1D2C]/20 text-[#F5F2EA] flex items-center justify-center">
              <UtensilsCrossed className="w-6 h-6" />
            </div>
            <p className="text-base font-bold text-[#F5F2EA]">
              Thực đơn đang được cập nhật hình ảnh
            </p>
          </div>
        )}

        {/* Stage or List Mode */}
        {!loading && !error && dishes.length > 0 && (
          mode === 'stage' ? (
            <ShowcaseStage dishes={dishes} />
          ) : (
            <ShowcaseListView dishes={dishes} />
          )
        )}

        {/* Final Reservation Scene ("Cảnh cuối") */}
        <section
          aria-label="Đặt bàn Phố Cổ"
          className="relative overflow-hidden py-24 px-4 sm:px-6 lg:px-8 text-center bg-[#120b08]"
        >
          {/* Blurred restaurant interior background */}
          <div className="absolute inset-0 overflow-hidden pointer-events-none" aria-hidden="true">
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img
              src="/images/homepage/desktop-05-noi-that-nha-hang.webp"
              alt=""
              className="w-full h-full object-cover blur-[14px] brightness-[0.45] saturate-[1.15] scale-110"
              loading="lazy"
            />
            <div
              className="absolute inset-0"
              style={{
                background:
                  'linear-gradient(to bottom, #120b08 0%, rgba(18,11,8,0.4) 30%, rgba(18,11,8,0.5) 70%, #120b08 100%)',
              }}
            />
          </div>

          <div className="relative z-10 max-w-xl mx-auto space-y-5">
            <h2 className="text-2xl sm:text-3xl font-bold text-[#F5F2EA] tracking-tight [text-wrap:balance]">
              Sẵn sàng thưởng thức hương vị Phố Cổ?
            </h2>
            <p className="text-sm sm:text-base text-[#F5F2EA]/80 leading-relaxed [text-wrap:balance]">
              Đặt bàn trước để chúng tôi chuẩn bị không gian chu đáo nhất cho bữa ăn của quý khách.
            </p>
            <div className="pt-2">
              <Link
                href="/#contact"
                className="inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98] shadow-lg"
              >
                Đặt bàn
              </Link>
            </div>
          </div>
        </section>
      </main>

      <GuestFooter />
    </div>
  );
}
