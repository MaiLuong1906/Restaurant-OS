'use client';

import * as React from 'react';
import Link from 'next/link';
import { Search, X, RefreshCw, UtensilsCrossed } from 'lucide-react';
import { customerMenuService } from '@/services/customerMenuService';
import type { CustomerDish } from '@/lib/customer-menu-data';
import { GuestFooter } from '@/components/guest/GuestFooter';
import { ShowcaseHeader } from './ShowcaseHeader';
import { ShowcaseCategoryCarousel } from './ShowcaseCategoryCarousel';

const CATEGORY_ORDER: Record<string, number> = {
  APPETIZER: 0,
  MAIN: 1,
  SOUP: 2,
  DESSERT: 3,
  DRINK: 4,
};

export default function GuestMenuShowcasePage() {
  const [dishes, setDishes] = React.useState<CustomerDish[]>([]);
  const [loading, setLoading] = React.useState<boolean>(true);
  const [error, setError] = React.useState<string | null>(null);
  const [searchQuery, setSearchQuery] = React.useState<string>('');

  const loadDishes = React.useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await customerMenuService.getPublicDishes({ isAvailable: true });
      setDishes(data.filter((d) => d.isAvailable !== false));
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

  const orderedDishes = React.useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const filtered = q
      ? dishes.filter((dish) => {
          const nameMatch = dish.name.toLowerCase().includes(q);
          const descMatch = (dish.description || '').toLowerCase().includes(q);
          return nameMatch || descMatch;
        })
      : dishes;

    return [...filtered].sort((a, b) => {
      const orderA = CATEGORY_ORDER[a.subCategory || 'MAIN'] ?? 99;
      const orderB = CATEGORY_ORDER[b.subCategory || 'MAIN'] ?? 99;
      return orderA - orderB;
    });
  }, [dishes, searchQuery]);

  return (
    <div className="min-h-screen overflow-x-hidden bg-[#F5F2EA] text-[#141210] font-sans antialiased selection:bg-[#8C1D2C] selection:text-white flex flex-col">
      <ShowcaseHeader />

      <main className="flex-1 pt-24 pb-16 px-4 sm:px-6 lg:px-8 max-w-7xl w-full mx-auto">
        {/* Page Intro Banner */}
        <section className="text-center max-w-2xl mx-auto mb-8">
          <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#E9E4DC]/70 text-xs font-semibold text-[#8C1D2C] mb-3">
            Tinh Hoa Ẩm Thực Hà Thành
          </div>
          <h1 className="text-3xl sm:text-4xl font-bold text-[#141210] tracking-tight">
            Thực Đơn Phố Cổ
          </h1>
          <p className="mt-2.5 text-sm text-[#7A6A58] leading-relaxed">
            Khám phá trọn vẹn hương vị truyền thống được chế biến mỗi ngày tại Phố Cổ.
          </p>
        </section>

        {/* Search Bar Only (no category filter tabs) */}
        <section aria-label="Tìm kiếm món ăn" className="mb-6">
          <div className="relative max-w-md mx-auto">
            <Search
              className="w-4 h-4 text-[#7A6A58] absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
              aria-hidden="true"
            />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Tìm món ăn..."
              aria-label="Tìm món ăn"
              className="w-full min-h-[44px] pl-10 pr-10 py-2.5 rounded-lg bg-white border border-[#E9E4DC] text-sm text-[#141210] placeholder:text-[#7A6A58]/70 focus:outline-none focus:border-[#8C1D2C] transition-colors"
            />
            {searchQuery.length > 0 && (
              <button
                type="button"
                onClick={() => setSearchQuery('')}
                aria-label="Xóa từ khóa tìm kiếm"
                className="absolute right-2 top-1/2 -translate-y-1/2 min-h-[36px] min-w-[36px] inline-flex items-center justify-center rounded-md text-[#7A6A58] hover:text-[#141210]"
              >
                <X className="w-4 h-4" />
              </button>
            )}
          </div>
        </section>

        {/* Loading State */}
        {loading && (
          <div
            aria-busy="true"
            aria-label="Đang tải thực đơn"
            className="flex gap-5 overflow-hidden py-6 px-4"
          >
            {Array.from({ length: 4 }).map((_, idx) => (
              <div
                key={idx}
                className="flex-none w-[80vw] sm:w-[300px] aspect-[4/3] bg-white border border-[#E9E4DC] rounded-xl animate-pulse"
              />
            ))}
          </div>
        )}

        {/* Error State */}
        {!loading && error && (
          <div
            role="alert"
            className="max-w-md mx-auto bg-white border border-[#E9E4DC] rounded-lg p-8 text-center space-y-4 shadow-xs"
          >
            <p className="text-base font-bold text-[#141210]">
              Không thể tải thực đơn
            </p>
            <p className="text-sm text-[#7A6A58]">{error}</p>
            <button
              type="button"
              onClick={loadDishes}
              className="inline-flex items-center justify-center gap-2 min-h-[48px] px-6 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors"
            >
              <RefreshCw className="w-4 h-4" />
              <span>Thử lại</span>
            </button>
          </div>
        )}

        {/* Empty State */}
        {!loading && !error && orderedDishes.length === 0 && (
          <div className="max-w-md mx-auto bg-white border border-[#E9E4DC] rounded-lg p-8 text-center space-y-4 shadow-xs">
            <div className="w-12 h-12 mx-auto rounded-full bg-[#F5F2EA] text-[#8C1D2C] flex items-center justify-center">
              <UtensilsCrossed className="w-6 h-6" />
            </div>
            <p className="text-base font-bold text-[#141210]">
              Chưa tìm thấy món phù hợp
            </p>
            <p className="text-sm text-[#7A6A58]">
              Hiện không có món ăn nào khớp với từ khóa bạn đã nhập.
            </p>
            {searchQuery.trim().length > 0 && (
              <button
                type="button"
                onClick={() => setSearchQuery('')}
                className="inline-flex items-center justify-center min-h-[48px] px-6 py-2.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#E9E4DC] text-[#141210] text-sm font-semibold transition-colors"
              >
                Xem toàn bộ thực đơn
              </button>
            )}
          </div>
        )}

        {/* Single Horizontal Dish Row */}
        {!loading && !error && orderedDishes.length > 0 && (
          <ShowcaseCategoryCarousel dishes={orderedDishes} />
        )}

        {/* Single Reservation CTA Banner */}
        <section className="mt-12 bg-white border border-[#E9E4DC] rounded-lg p-8 text-center space-y-4 shadow-xs">
          <h2 className="text-xl sm:text-2xl font-bold text-[#141210]">
            Sẵn sàng thưởng thức hương vị Phố Cổ?
          </h2>
          <p className="text-sm text-[#7A6A58] max-w-xl mx-auto">
            Đặt bàn trước để chúng tôi chuẩn bị không gian chu đáo nhất cho bữa ăn của quý khách.
          </p>
          <div>
            <Link
              href="/#contact"
              className="inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors active:scale-[0.98] shadow-xs"
            >
              Đặt bàn
            </Link>
          </div>
        </section>
      </main>

      <GuestFooter />
    </div>
  );
}
