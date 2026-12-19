'use client';

import * as React from 'react';
import { Search, X, UtensilsCrossed } from 'lucide-react';
import type { CustomerDish } from '../../../lib/customer-menu-data';
import { matchesVietnameseSearch } from '../../../lib/utils';

interface ShowcaseListViewProps {
  dishes: CustomerDish[];
}

export function ShowcaseListView({ dishes }: ShowcaseListViewProps) {
  const [searchQuery, setSearchQuery] = React.useState('');

  const filteredDishes = React.useMemo(() => {
    if (!searchQuery.trim()) return dishes;
    return dishes.filter((d) => {
      const nameMatch = matchesVietnameseSearch(d.name, searchQuery);
      const descMatch = matchesVietnameseSearch(d.description, searchQuery);
      return nameMatch || descMatch;
    });
  }, [dishes, searchQuery]);

  return (
    <section
      aria-label="Danh sách món ăn"
      className="max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-12"
    >
      {/* Search Bar (only in List view) */}
      <div className="relative max-w-md mx-auto mb-10">
        <Search
          className="w-4 h-4 text-[#F5F2EA]/60 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none"
          aria-hidden="true"
        />
        <input
          type="search"
          value={searchQuery}
          onChange={(e) => setSearchQuery(e.target.value)}
          placeholder="Tìm món ăn theo tên..."
          aria-label="Tìm món ăn"
          className="w-full min-h-[44px] pl-10 pr-10 py-2.5 rounded-lg bg-[#1c120e] border border-[#F5F2EA]/20 text-sm text-[#F5F2EA] placeholder:text-[#F5F2EA]/50 focus:outline-none focus:border-[#8C1D2C] transition-colors"
        />
        {searchQuery.length > 0 && (
          <button
            type="button"
            onClick={() => setSearchQuery('')}
            aria-label="Xóa từ khóa tìm kiếm"
            className="absolute right-2 top-1/2 -translate-y-1/2 min-h-[36px] min-w-[36px] inline-flex items-center justify-center rounded-md text-[#F5F2EA]/70 hover:text-[#F5F2EA]"
          >
            <X className="w-4 h-4" />
          </button>
        )}
      </div>

      {filteredDishes.length === 0 ? (
        <div className="max-w-md mx-auto bg-[#1c120e] border border-[#F5F2EA]/15 rounded-xl p-8 text-center space-y-4">
          <div className="w-12 h-12 mx-auto rounded-full bg-[#8C1D2C]/20 text-[#F5F2EA] flex items-center justify-center">
            <UtensilsCrossed className="w-6 h-6" />
          </div>
          <p className="text-base font-bold text-[#F5F2EA]">
            Chưa tìm thấy món phù hợp
          </p>
          <button
            type="button"
            onClick={() => setSearchQuery('')}
            className="inline-flex items-center justify-center min-h-[44px] px-5 py-2 rounded-lg border border-[#F5F2EA]/25 text-sm font-semibold text-[#F5F2EA] hover:bg-[#F5F2EA]/10 transition-colors"
          >
            Xem toàn bộ thực đơn
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6">
          {filteredDishes.map((dish) => {
            const trimmedDesc = dish.description?.trim() ?? '';
            return (
              <article
                key={dish.id}
                className="bg-[#1c120e] border border-[#F5F2EA]/15 rounded-[18px] overflow-hidden flex flex-col"
              >
                <div className="relative aspect-[3/4] w-full overflow-hidden">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img
                    src={dish.imageUrl}
                    alt={dish.name}
                    className="w-full h-full object-cover saturate-[1.15]"
                    loading="lazy"
                  />
                </div>
                <div className="p-5 flex-1 flex flex-col justify-start">
                  <h3 className="text-lg font-bold text-[#F5F2EA] leading-snug">
                    {dish.name}
                  </h3>
                  {trimmedDesc.length > 0 && (
                    <p className="mt-2 text-xs sm:text-sm text-[#F5F2EA]/75 leading-relaxed">
                      {trimmedDesc}
                    </p>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}
