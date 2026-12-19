'use client';

import { useState, useEffect, useRef } from 'react';
import {
  CustomerDish,
  FALLBACK_DISH_IMAGE,
  triggerHaptic,
} from '@/lib/customer-menu-data';
import { formatVND } from '@/lib/utils';
import {
  X,
  Plus,
  Minus,
  Check,
  Leaf,
  Info,
  Utensils,
} from 'lucide-react';

export interface DishDetailSheetProps {
  dish: CustomerDish | null;
  onClose: () => void;
  onAddToCart: (
    dish: CustomerDish,
    selectedModifiers: { name: string; selected: string; extraPrice: number }[],
    note: string,
    quantity: number
  ) => void;
}

export function DishDetailSheet({
  dish,
  onClose,
  onAddToCart,
}: DishDetailSheetProps) {
  // State cho tuỳ chọn động (Dynamic Option Groups từ Backend)
  const [selectedOptions, setSelectedOptions] = useState<Record<string, string[]>>({});

  // State cho dữ liệu tĩnh cũ (Legacy portionSizes & addons fallback)
  const [selectedPortionId, setSelectedPortionId] = useState<string>('');
  const [selectedAddonIds, setSelectedAddonIds] = useState<string[]>([]);

  const [chefNote, setChefNote] = useState('');
  const [quantity, setQuantity] = useState(1);
  const [addedSuccess, setAddedSuccess] = useState(false);
  const closeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    if (dish) {
      // Khởi tạo tùy chọn động nếu món có optionGroups
      if (dish.optionGroups && dish.optionGroups.length > 0) {
        const initialSelected: Record<string, string[]> = {};
        dish.optionGroups.forEach((group) => {
          const isSingle = (group.maxSelections ?? 1) === 1;
          const defaultItems = group.items.filter((it) => it.isDefault && it.isAvailable !== false);

          if (isSingle) {
            if (defaultItems.length > 0) {
              initialSelected[group.id] = [defaultItems[0].id];
            } else if (group.isRequired && group.items.length > 0) {
              const firstAvail = group.items.find((it) => it.isAvailable !== false) || group.items[0];
              initialSelected[group.id] = [firstAvail.id];
            } else {
              initialSelected[group.id] = [];
            }
          } else {
            const max = group.maxSelections ?? 99;
            initialSelected[group.id] = defaultItems.slice(0, max).map((it) => it.id);
          }
        });
        setSelectedOptions(initialSelected);
      } else {
        setSelectedOptions({});
      }

      // Khởi tạo legacy portionSizes & addons
      setSelectedPortionId(dish.portionSizes?.[0]?.id || '');
      setSelectedAddonIds([]);
      setChefNote('');
      setQuantity(1);
      setAddedSuccess(false);
    }
    return () => {
      if (closeTimerRef.current) {
        clearTimeout(closeTimerRef.current);
      }
    };
  }, [dish]);

  useEffect(() => {
    if (!dish) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [dish, onClose]);

  if (!dish) return null;

  const isAvailable = dish.isAvailable !== false;
  const isOutOfPortions =
    typeof dish.availablePortions === 'number' && dish.availablePortions <= 0;
  const canOrder = isAvailable && !isOutOfPortions;
  const hasDynamicOptions = Boolean(dish.optionGroups && dish.optionGroups.length > 0);

  const portionOptions = dish.portionSizes ?? [];
  const addonOptions = dish.addons ?? [];
  const activePortion =
    portionOptions.find((p) => p.id === selectedPortionId) || portionOptions[0];

  // Tính tổng phụ thu VND từ các tùy chọn / topping đã chọn (đồng bộ với Backend OrderService)
  const optionsExtraPrice = (() => {
    if (hasDynamicOptions && dish.optionGroups) {
      let extra = 0;
      dish.optionGroups.forEach((group) => {
        const selectedItemIds = selectedOptions[group.id] || [];
        (group.items ?? []).forEach((item) => {
          if (selectedItemIds.includes(item.id) && (item.extraPrice ?? 0) > 0) {
            extra += item.extraPrice;
          }
        });
      });
      return extra;
    }
    return addonOptions
      .filter((a) => selectedAddonIds.includes(a.id))
      .reduce((sum, a) => sum + (a.extraPrice || 0), 0);
  })();

  const baseUnitPrice =
    !hasDynamicOptions && activePortion ? activePortion.price : dish.price;
  const unitFinalPrice = baseUnitPrice + optionsExtraPrice;
  const totalAmount = unitFinalPrice * quantity;

  // Handler toggle dynamic options
  const handleSelectSingleOption = (groupId: string, itemId: string, isRequired: boolean) => {
    triggerHaptic(10);
    setSelectedOptions((prev) => {
      const current = prev[groupId] || [];
      if (!isRequired && current.includes(itemId)) {
        return { ...prev, [groupId]: [] };
      }
      return { ...prev, [groupId]: [itemId] };
    });
  };

  const handleToggleMultiOption = (groupId: string, itemId: string, maxSelections: number) => {
    triggerHaptic(10);
    setSelectedOptions((prev) => {
      const current = prev[groupId] || [];
      if (current.includes(itemId)) {
        return { ...prev, [groupId]: current.filter((id) => id !== itemId) };
      }
      if (current.length >= maxSelections) {
        return prev;
      }
      return { ...prev, [groupId]: [...current, itemId] };
    });
  };

  const toggleLegacyAddon = (id: string) => {
    triggerHaptic(10);
    setSelectedAddonIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]
    );
  };

  // Kiểm tra tính hợp lệ của các nhóm bắt buộc chọn
  const missingRequiredGroups = hasDynamicOptions && dish.optionGroups
    ? dish.optionGroups.filter((group) => {
        const minRequired = group.isRequired
          ? Math.max(1, group.minSelections ?? 1)
          : (group.minSelections ?? 0);
        const selectedCount = (selectedOptions[group.id] || []).length;
        return selectedCount < minRequired;
      })
    : [];
  const isOptionsSelectionValid = missingRequiredGroups.length === 0;

  const handleConfirmAdd = () => {
    if (addedSuccess || !canOrder || !isOptionsSelectionValid) return;
    triggerHaptic(20);
    const modifiers: { name: string; selected: string; extraPrice: number; optionId?: string }[] = [];

    if (hasDynamicOptions && dish.optionGroups) {
      dish.optionGroups.forEach((group) => {
        const selectedItemIds = selectedOptions[group.id] || [];
        (group.items ?? [])
          .filter((item) => selectedItemIds.includes(item.id))
          .forEach((item) => {
            modifiers.push({
              name: group.name,
              selected: item.name,
              extraPrice: item.extraPrice ?? 0,
              optionId: item.id,
            });
          });
      });
    } else {
      // Legacy fallback
      if (
        activePortion &&
        portionOptions.length > 0 &&
        activePortion.id !== portionOptions[0].id
      ) {
        modifiers.push({
          name: 'Kích thước phần',
          selected: activePortion.label,
          extraPrice: Math.max(0, activePortion.price - dish.price),
        });
      }

      addonOptions
        .filter((a) => selectedAddonIds.includes(a.id))
        .forEach((addon) => {
          modifiers.push({
            name: 'Món kèm',
            selected: addon.label,
            extraPrice: addon.extraPrice ?? 0,
          });
        });
    }

    onAddToCart(dish, modifiers, chefNote.trim(), quantity);
    setAddedSuccess(true);
    if (closeTimerRef.current) {
      clearTimeout(closeTimerRef.current);
    }
    closeTimerRef.current = setTimeout(() => {
      onClose();
    }, 600);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Chi tiết món ${dish.name}`}
      onClick={onClose}
      className="fixed inset-0 z-[60] flex flex-col justify-end bg-[#342f2e]/55 backdrop-blur-xs"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="mx-auto flex max-h-[88vh] w-full max-w-md flex-col overflow-hidden rounded-t-[28px] bg-[#fff8f6] text-[#1e1b1a] shadow-2xl"
      >
        {/* Top Grab Pill */}
        <div className="flex w-full items-center justify-center pt-2 pb-1 bg-[#fff8f6]">
          <div className="h-1 w-10 rounded-full bg-[#e7e1dd]" />
        </div>

        {/* Hero Image */}
        <div className="relative h-52 w-full shrink-0 overflow-hidden bg-[#efe6e4]">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            src={dish.imageUrl || FALLBACK_DISH_IMAGE}
            alt={dish.name}
            onError={(e) => {
              e.currentTarget.src = FALLBACK_DISH_IMAGE;
            }}
            className="h-full w-full object-cover select-none"
          />
          <div className="absolute inset-0 bg-gradient-to-t from-[#fff8f6] via-transparent to-black/30" />

          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng chi tiết món"
            className="absolute top-3 right-3 flex h-10 w-10 items-center justify-center rounded-full bg-[#fff8f6]/90 text-[#1e1b1a] shadow-md active:scale-95 transition-transform cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>

          {dish.isVegetarian ? (
            <div className="absolute bottom-3 left-4 flex items-center gap-1.5 rounded-full bg-[#00873a] px-2.5 py-1 text-white shadow-xs">
              <Leaf className="h-3.5 w-3.5" />
              <span className="text-xs font-bold uppercase tracking-wider">
                Món Chay Thanh Đạm
              </span>
            </div>
          ) : (
            <div className="absolute bottom-3 left-4 flex items-center gap-1.5 rounded-full bg-[#9a401c] px-2.5 py-1 text-white shadow-xs">
              <Utensils className="h-3.5 w-3.5" />
              <span className="text-xs font-bold uppercase tracking-wider">
                Chuẩn Vị Truyền Thống
              </span>
            </div>
          )}
        </div>

        {/* Scrollable Options */}
        <div className="flex-1 overflow-y-auto px-4 pt-2 pb-6 space-y-5">
          {/* Title & Base Price */}
          <div>
            <h2 className="font-display text-xl font-bold tracking-tight text-[#1e1b1a]">
              {dish.name}
            </h2>
            <div className="mt-1 flex items-baseline gap-2">
              <span className="ops-nums font-display text-lg font-bold text-[#9a401c]">
                {formatVND(dish.price)}
              </span>
              {dish.badge ? (
                <span className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                  !isAvailable
                    ? 'bg-amber-100 text-amber-800'
                    : 'bg-[#efe6e4] text-[#56423c]'
                }`}>
                  {dish.badge?.toLowerCase().includes('combo') ? 'Combo' : dish.badge}
                </span>
              ) : null}
            </div>
            {dish.description && (
              <p className="mt-2 text-xs leading-relaxed text-[#56423c]">
                {dish.description}
              </p>
            )}
          </div>

          {!canOrder && (
            <div className="rounded-xl bg-amber-50 border border-amber-200/80 p-3 text-xs text-amber-900 flex items-start gap-2.5">
              <Info className="h-4 w-4 shrink-0 mt-0.5 text-amber-700" />
              <div className="space-y-0.5">
                <p className="font-semibold">
                  {!isAvailable
                    ? 'Món ăn này hiện đang tạm hết phục vụ tại bếp.'
                    : 'Món ăn này hiện đã hết suất phục vụ trong ca.'}
                </p>
                {dish.soldOutReason ? (
                  <p className="text-amber-800">Lý do: {dish.soldOutReason}</p>
                ) : (
                  <p className="text-amber-800">Quý khách vui lòng tham khảo các món ăn khác trong thực đơn.</p>
                )}
              </div>
            </div>
          )}

          {isAvailable &&
            typeof dish.availablePortions === 'number' &&
            dish.availablePortions > 0 &&
            dish.availablePortions <= 5 && (
              <div className="rounded-xl bg-amber-50 border border-amber-200/80 px-3 py-2 text-xs text-amber-900 flex items-center gap-2">
                <Info className="h-4 w-4 shrink-0 text-amber-700" />
                <span>
                  Sắp hết món — bếp chỉ còn <strong className="font-bold">{dish.availablePortions} suất</strong> phục vụ.
                </span>
              </div>
            )}

          {/* DYNAMIC OPTION GROUPS (Từ Backend & Master BOM) */}
          {hasDynamicOptions && dish.optionGroups && dish.optionGroups.map((group) => {
            const isSingle = (group.maxSelections ?? 1) === 1;
            const max = group.maxSelections ?? 1;
            const selectedItemIds = selectedOptions[group.id] || [];
            const isMissing = missingRequiredGroups.some((g) => g.id === group.id);

            return (
              <div key={group.id} className="space-y-2">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-1.5">
                    <span className="font-display text-sm font-bold text-[#1e1b1a]">
                      {group.name}
                    </span>
                    {group.isRequired && (
                      <span className="h-1.5 w-1.5 rounded-full bg-[#9a401c]" />
                    )}
                  </div>
                  <div className="flex items-center gap-1.5">
                    {group.isRequired ? (
                      <span className="rounded-full bg-[#ffdbcf] px-2.5 py-0.5 text-xs font-bold text-[#9a401c]">
                        Bắt buộc
                      </span>
                    ) : (
                      <span className="text-xs font-medium text-[#615e5b]">
                        Tùy chọn
                      </span>
                    )}
                    <span className="rounded-md bg-white border border-[#e7e1dd] px-1.5 py-0.5 text-xs font-mono font-medium text-[#56423c]">
                      {isSingle ? 'Chọn 1' : `Tối đa ${max}`}
                    </span>
                  </div>
                </div>

                <p className={`text-xs ${isMissing ? 'text-rose-600 font-semibold' : 'text-[#615e5b]'}`}>
                  {isMissing
                    ? `Vui lòng chọn ít nhất ${group.minSelections ?? 1} lựa chọn`
                    : isSingle
                      ? 'Chọn 1 lựa chọn phù hợp khẩu vị'
                      : `Có thể chọn tối đa ${max} lựa chọn`}
                </p>

                <div className="space-y-2 pt-1">
                  {group.items.map((item) => {
                    const isSelected = selectedItemIds.includes(item.id);
                    const isItemAvailable = item.isAvailable !== false;

                    return (
                      <button
                        key={item.id}
                        type="button"
                        disabled={!isItemAvailable}
                        onClick={() => {
                          if (isSingle) {
                            handleSelectSingleOption(group.id, item.id, Boolean(group.isRequired));
                          } else {
                            handleToggleMultiOption(group.id, item.id, max);
                          }
                        }}
                        className={`flex w-full items-center justify-between rounded-xl p-3.5 text-left transition-all cursor-pointer ${
                          !isItemAvailable
                            ? 'bg-stone-100 opacity-50 cursor-not-allowed'
                            : isSelected
                              ? 'bg-[#f5ecea] ring-1.5 ring-[#9a401c]'
                              : 'bg-[#fbf2f0] hover:bg-[#f5ecea]'
                        }`}
                      >
                        <div className="flex items-center gap-3">
                          {isSingle ? (
                            <div
                              className={`flex h-5 w-5 items-center justify-center rounded-full shrink-0 ${
                                isSelected ? 'bg-[#9a401c]' : 'bg-[#e9e1df]'
                              }`}
                            >
                              {isSelected ? (
                                <div className="h-2 w-2 rounded-full bg-white" />
                              ) : null}
                            </div>
                          ) : (
                            <div
                              className={`flex h-5 w-5 items-center justify-center rounded-md shrink-0 ${
                                isSelected ? 'bg-[#9a401c] text-white' : 'bg-[#e9e1df]'
                              }`}
                            >
                              {isSelected ? <Check className="h-3.5 w-3.5 stroke-[3]" /> : null}
                            </div>
                          )}
                          <div>
                            <p className="text-xs font-bold text-[#1e1b1a]">
                              {item.name}
                            </p>
                            {!isItemAvailable && (
                              <p className="text-xs text-rose-500 font-medium">Tạm hết</p>
                            )}
                          </div>
                        </div>

                        {(item.extraPrice ?? 0) > 0 && (
                          <span className="shrink-0 font-mono text-xs font-bold text-[#9a401c]">
                            +{formatVND(item.extraPrice)}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              </div>
            );
          })}

          {/* FALLBACK LEGACY Group 1: Portion Size (Chỉ hiển thị khi không có dynamic options và có portionSizes) */}
          {!hasDynamicOptions && portionOptions.length > 0 && (
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-1.5">
                  <span className="font-display text-sm font-bold text-[#1e1b1a]">
                    Kích thước phần
                  </span>
                  <span className="h-1.5 w-1.5 rounded-full bg-[#9a401c]" />
                </div>
                <span className="rounded-full bg-[#ffdbcf] px-2.5 py-0.5 text-xs font-bold text-[#9a401c]">
                  Bắt buộc
                </span>
              </div>
              <p className="text-xs text-[#615e5b]">
                Vui lòng chọn 1 kích cỡ phù hợp khẩu phần của bạn
              </p>

              <div className="space-y-2 pt-1">
                {portionOptions.map((option) => {
                  const isSelected = activePortion?.id === option.id;
                  return (
                    <button
                      key={option.id}
                      type="button"
                      onClick={() => {
                        triggerHaptic(10);
                        setSelectedPortionId(option.id);
                      }}
                      className={`flex w-full items-center justify-between rounded-xl p-3.5 text-left transition-all ${
                        isSelected
                          ? 'bg-[#f5ecea] ring-1.5 ring-[#9a401c]'
                          : 'bg-[#fbf2f0] hover:bg-[#f5ecea]'
                      }`}
                    >
                      <div className="flex items-center gap-3">
                        <div
                          className={`flex h-5 w-5 items-center justify-center rounded-full ${
                            isSelected ? 'bg-[#9a401c]' : 'bg-[#e9e1df]'
                          }`}
                        >
                          {isSelected ? (
                            <div className="h-2 w-2 rounded-full bg-white" />
                          ) : null}
                        </div>
                        <div>
                          <p className="text-xs font-bold text-[#1e1b1a]">
                            {option.label}
                          </p>
                          <p className="text-xs text-[#615e5b]">
                            {option.subtext}
                          </p>
                        </div>
                      </div>
                      {/* M1 & NEW-FE-MF-2a: không hiển thị giá riêng ở legacy portion để đồng nhất đơn giá */}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* FALLBACK LEGACY Group 2: Add-ons (Chỉ hiển thị khi không có dynamic options và có addons) */}
          {!hasDynamicOptions && addonOptions.length > 0 && (
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="font-display text-sm font-bold text-[#1e1b1a]">
                  Món ăn kèm thêm
                </span>
                <span className="text-xs font-medium text-[#615e5b]">
                  Tùy chọn
                </span>
              </div>
              <p className="text-xs text-[#615e5b]">
                Chọn thêm đồ ăn kèm theo sở thích vị giác của bạn
              </p>

              <div className="space-y-2 pt-1">
                {addonOptions.map((addon) => {
                  const isChecked = selectedAddonIds.includes(addon.id);
                  return (
                    <button
                      key={addon.id}
                      type="button"
                      onClick={() => toggleLegacyAddon(addon.id)}
                      className={`flex w-full items-center justify-between rounded-xl p-3.5 text-left transition-all ${
                        isChecked
                          ? 'bg-[#f5ecea] ring-1.5 ring-[#9a401c]'
                          : 'bg-[#fbf2f0] hover:bg-[#f5ecea]'
                      }`}
                    >
                      <div className="flex items-center gap-3">
                        <div
                          className={`flex h-5 w-5 items-center justify-center rounded-md ${
                            isChecked
                              ? 'bg-[#9a401c] text-white'
                              : 'bg-[#e9e1df]'
                          }`}
                        >
                          {isChecked ? <Check className="h-3.5 w-3.5" /> : null}
                        </div>
                        <div>
                          <p className="text-xs font-bold text-[#1e1b1a]">
                            {addon.label}
                          </p>
                          <p className="text-xs text-[#615e5b]">
                            {addon.subtext}
                          </p>
                        </div>
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* Group 3: Chef Note */}
          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="font-display text-sm font-bold text-[#1e1b1a]">
                Ghi chú cho đầu bếp
              </span>
              <span className="text-xs text-[#615e5b]">Không bắt buộc</span>
            </div>
            <textarea
              rows={3}
              value={chefNote}
              onChange={(e) => setChefNote(e.target.value)}
              placeholder="Ví dụ: Ít ớt cay, rán giòn kỹ, để nước chấm riêng không lấy hạt tiêu..."
              className="w-full resize-none rounded-xl bg-[#fbf2f0] p-3.5 text-xs text-[#1e1b1a] placeholder:text-[#89726a] focus:bg-[#efe6e4] focus:outline-none focus:ring-1 focus:ring-[#9a401c]"
            />
            <div className="flex items-center gap-1.5 px-1 text-xs text-[#615e5b]">
              <Info className="h-3.5 w-3.5 shrink-0" />
              <span>
                Đầu bếp sẽ chuẩn bị món theo đúng khẩu vị riêng của quý khách.
              </span>
            </div>
          </div>
        </div>

        {/* Sticky Bottom Add-to-Cart Bar */}
        <div className="shrink-0 border-t border-[#dcc1b8]/50 bg-[#fff8f6] px-4 py-3.5 shadow-[0_-6px_24px_-6px_rgba(41,37,36,0.12)]">
          {canOrder ? (
            <div className="flex items-center gap-3">
              {/* Stepper */}
              <div className="flex shrink-0 items-center justify-between rounded-full bg-[#efe6e4] px-1.5 py-1 min-w-[110px]">
                <button
                  type="button"
                  disabled={quantity <= 1}
                  onClick={() => setQuantity((q) => Math.max(1, q - 1))}
                  aria-label="Giảm số lượng"
                  className="flex h-9 w-9 items-center justify-center rounded-full bg-[#fff8f6] text-[#1e1b1a] shadow-xs active:scale-90 transition-transform disabled:opacity-40 cursor-pointer"
                >
                  <Minus className="h-4 w-4" />
                </button>
                <span className="ops-nums px-2 text-sm font-bold text-[#1e1b1a]">
                  {quantity}
                </span>
                <button
                  type="button"
                  disabled={
                    typeof dish.availablePortions === 'number' &&
                    dish.availablePortions >= 0 &&
                    quantity >= dish.availablePortions
                  }
                  onClick={() =>
                    setQuantity((q) =>
                      typeof dish.availablePortions === 'number' && dish.availablePortions >= 0
                        ? Math.min(dish.availablePortions, q + 1)
                        : q + 1
                    )
                  }
                  aria-label="Tăng số lượng"
                  className="flex h-9 w-9 items-center justify-center rounded-full bg-[#fff8f6] text-[#1e1b1a] shadow-xs active:scale-90 transition-transform cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed"
                >
                  <Plus className="h-4 w-4" />
                </button>
              </div>

              {/* Add CTA */}
              <button
                type="button"
                disabled={!isOptionsSelectionValid}
                onClick={handleConfirmAdd}
                className={`flex min-h-[48px] flex-1 items-center justify-between rounded-full px-4 text-xs font-bold text-white shadow-md transition-all active:scale-[0.98] ${
                  addedSuccess
                    ? 'bg-[#00873a]'
                    : !isOptionsSelectionValid
                      ? 'bg-stone-300 text-stone-500 cursor-not-allowed'
                      : 'bg-[#9a401c] hover:bg-[#ba5831] cursor-pointer'
                }`}
              >
                {addedSuccess ? (
                  <span className="flex w-full items-center justify-center gap-1.5">
                    <Check className="h-4 w-4" />
                    <span>Đã thêm vào giỏ!</span>
                  </span>
                ) : !isOptionsSelectionValid ? (
                  <span className="flex w-full items-center justify-center text-xs">
                    Vui lòng chọn tùy chọn bắt buộc
                  </span>
                ) : (
                  <>
                    <span className="flex items-center gap-1.5">
                      <Utensils className="h-4 w-4" />
                      <span>Thêm vào giỏ</span>
                    </span>
                    <span className="ops-nums text-sm font-extrabold">
                      {formatVND(totalAmount)}
                    </span>
                  </>
                )}
              </button>
            </div>
          ) : (
            <button
              type="button"
              disabled
              className="flex min-h-[48px] w-full items-center justify-center rounded-full px-4 text-xs font-bold text-stone-500 bg-stone-200 cursor-not-allowed"
            >
              Món ăn tạm hết • Không thể đặt
            </button>
          )}
        </div>
      </div>
    </div>
  );
}