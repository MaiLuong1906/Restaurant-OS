'use client';

import * as React from 'react';
import Link from 'next/link';
import { Search, X, RefreshCw, UtensilsCrossed } from 'lucide-react';
import { customerMenuService } from '@/services/customerMenuService';
import type { CustomerDish } from '@/lib/customer-menu-data';
import { GuestFooter } from '@/components/guest/GuestFooter';
import { ShowcaseHeader } from './ShowcaseHeader';
import { ShowcaseDishCard } from './ShowcaseDishCard';

type ShowcaseCategoryKey = 'ALL' | 'APPETIZER' | 'MAIN' | 'SOUP' | 'DESSERT' | 'DRINK';

const SHOWCASE_CATEGORIES: {
  key: Exclude<ShowcaseCategoryKey, 'ALL'>;
  label: string;
}[] = [
  { key: 'APPETIZER', label: 'Khai vị' },
  { key: 'MAIN', label: 'Món chính' },
  { key: 'SOUP', label: 'Món nước & Lẩu' },
  { key: 'DESSERT', label: 'Tráng miệng' },
  { key: 'DRINK', label: 'Đồ uống' },
];

export default function GuestMenuShowcasePage() {
  const [dishes, setDishes] = React.useState<CustomerDish[]>([]);
  const [loading, setLoading] = React.useState<boolean>(true);
  const [error, setError] = React.useState<string | null>(null);
  const [activeCategory, setActiveCategory] = React.useState<ShowcaseCategoryKey>('ALL');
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

  const filteredDishes = React.useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return dishes.filter((dish) => {
      if (activeCategory !== 'ALL' && (dish.subCategory || 'MAIN') !== activeCategory) {
        return false;
      }
      if (!q) return true;
      const nameMatch = dish.name.toLowerCase().includes(q);
      const descMatch = (dish.description || '').toLowerCase().includes(q);
      return nameMatch || descMatch;
    });
  }, [dishes, activeCategory, searchQuery]);

  const groupedSections = React.useMemo(() => {
    const targetCategories =
      activeCategory === 'ALL'
        ? SHOWCASE_CATEGORIES
        : SHOWCASE_CATEGORIES.filter((c) => c.key === activeCategory);

    return targetCategories
      .map((cat) => ({
        ...cat,
        items: filteredDishes.filter((d) => (d.subCategory || 'MAIN') === cat.key),
      }))
      .filter((section) => section.items.length > 0);
  }, [activeCategory, filteredDishes]);

  const categoryCounts = React.useMemo(() => {
    const counts: Record<ShowcaseCategoryKey, number> = {
      ALL: dishes.length,
      APPETIZER: 0,
      MAIN: 0,
      SOUP: 0,
      DESSERT: 0,
      DRINK: 0,
    };
    for (const d of dishes) {
      const key = d.subCategory || 'MAIN';
      counts[key] += 1;
    }
    return counts;
  }, [dishes]);

  return (
    <div className="min-h-screen bg-[#F5F2EA] text-[#141210] font-sans antialiased selection:bg-[#8C1D2C] selection:text-white flex flex-col">
      <ShowcaseHeader />

      <main className="flex-1 pt-24 pb-16 px-4 sm:px-6 lg:px-8 max-w-7xl w-full mx-auto">
        {/* Page Intro Banner */}
        <section className="text-center max-w-2xl mx-auto mb-10">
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

        {/* Search & Category Filters */}
        <section
          aria-label="Tìm kiếm và lọc thực đơn"
          className="mb-10 space-y-4"
        >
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

          <div
            role="tablist"
            aria-label="Danh mục món ăn"
            className="flex flex-wrap items-center justify-center gap-2"
          >
            <button
              type="button"
              role="tab"
              aria-selected={activeCategory === 'ALL'}
              onClick={() => setActiveCategory('ALL')}
              className={`min-h-[44px] px-4 py-2 rounded-lg text-sm font-semibold transition-colors ${
                activeCategory === 'ALL'
                  ? 'bg-[#8C1D2C] text-white shadow-xs'
                  : 'bg-white border border-[#E9E4DC] text-[#141210] hover:bg-[#E9E4DC]/50'
              }`}
            >
              Tất cả ({categoryCounts.ALL})
            </button>
            {SHOWCASE_CATEGORIES.map((cat) => (
              <button
                key={cat.key}
                type="button"
                role="tab"
                aria-selected={activeCategory === cat.key}
                onClick={() => setActiveCategory(cat.key)}
                className={`min-h-[44px] px-4 py-2 rounded-lg text-sm font-semibold transition-colors ${
                  activeCategory === cat.key
                    ? 'bg-[#8C1D2C] text-white shadow-xs'
                    : 'bg-white border border-[#E9E4DC] text-[#141210] hover:bg-[#E9E4DC]/50'
                }`}
              >
                {cat.label} ({categoryCounts[cat.key]})
              </button>
            ))}
          </div>
        </section>

        {/* Loading State */}
        {loading && (
          <div
            aria-busy="true"
            aria-label="Đang tải thực đơn"
            className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-6"
          >
            {Array.from({ length: 8 }).map((_, idx) => (
              <div
                key={idx}
                className="bg-white border border-[#E9E4DC] rounded-lg overflow-hidden animate-pulse"
              >
                <div className="aspect-4/3 w-full bg-[#E9E4DC]/60" />
                <div className="p-4 space-y-3">
                  <div className="h-4 w-3/4 rounded bg-[#E9E4DC]/70" />
                  <div className="h-3 w-full rounded bg-[#E9E4DC]/50" />
                  <div className="h-4 w-1/3 rounded bg-[#E9E4DC]/70 pt-2" />
                </div>
              </div>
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
        {!loading && !error && groupedSections.length === 0 && (
          <div className="max-w-md mx-auto bg-white border border-[#E9E4DC] rounded-lg p-8 text-center space-y-4 shadow-xs">
            <div className="w-12 h-12 mx-auto rounded-full bg-[#F5F2EA] text-[#8C1D2C] flex items-center justify-center">
              <UtensilsCrossed className="w-6 h-6" />
            </div>
            <p className="text-base font-bold text-[#141210]">
              Chưa tìm thấy món phù hợp
            </p>
            <p className="text-sm text-[#7A6A58]">
              Hiện không có món ăn nào khớp với bộ lọc hoặc từ khóa bạn đã chọn.
            </p>
            {(activeCategory !== 'ALL' || searchQuery.trim().length > 0) && (
              <button
                type="button"
                onClick={() => {
                  setActiveCategory('ALL');
                  setSearchQuery('');
                }}
                className="inline-flex items-center justify-center min-h-[48px] px-6 py-2.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#E9E4DC] text-[#141210] text-sm font-semibold transition-colors"
              >
                Xem toàn bộ thực đơn
              </button>
            )}
          </div>
        )}

        {/* Dish Sections by Category */}
        {!loading && !error && groupedSections.length > 0 && (
          <div className="space-y-12">
            {groupedSections.map((section) => (
              <section key={section.key} aria-labelledby={`cat-${section.key}`}>
                <div className="flex items-baseline justify-between border-b border-[#E9E4DC] pb-3 mb-6">
                  <h2
                    id={`cat-${section.key}`}
                    className="text-xl sm:text-2xl font-bold text-[#141210] tracking-tight"
                  >
                    {section.label}
                  </h2>
                  <span className="text-xs font-semibold text-[#7A6A58]">
                    {section.items.length} món
                  </span>
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-6">
                  {section.items.map((dish) => (
                    <ShowcaseDishCard key={dish.id} dish={dish} />
                  ))}
                </div>
              </section>
            ))}
          </div>
        )}

        {/* Single Reservation CTA Banner */}
        <section className="mt-16 bg-white border border-[#E9E4DC] rounded-lg p-8 text-center space-y-4 shadow-xs">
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
