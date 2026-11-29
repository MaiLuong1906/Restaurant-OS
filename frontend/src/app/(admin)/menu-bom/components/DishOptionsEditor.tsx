'use client';

import * as React from 'react';
import { Plus, Trash2, Layers, AlertCircle, Check } from 'lucide-react';
import { DishOptionGroup, DishOptionItem } from '@/types/dish';

export interface DishOptionsEditorProps {
  optionGroups: DishOptionGroup[];
  onChange: (groups: DishOptionGroup[]) => void;
}

/**
 * Component Cấu Hình Nhóm Tùy Chọn Món Ăn (Dish Options & Modifiers Editor)
 * Dùng trong modal tạo / sửa món ăn tại Master Menu & BOM.
 */
export function DishOptionsEditor({ optionGroups, onChange }: DishOptionsEditorProps) {
  // Thêm một nhóm tùy chọn mới
  const handleAddGroup = () => {
    const newGroup: DishOptionGroup = {
      id: `group_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`,
      name: '',
      isRequired: true,
      minSelections: 1,
      maxSelections: 1,
      items: [
        {
          id: `opt_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`,
          name: '',
          extraPrice: 0,
          isDefault: true,
          isAvailable: true,
        },
      ],
    };
    onChange([...optionGroups, newGroup]);
  };

  // Cập nhật thông tin nhóm
  const handleUpdateGroup = (groupIndex: number, updates: Partial<DishOptionGroup>) => {
    const next = [...optionGroups];
    next[groupIndex] = { ...next[groupIndex], ...updates };
    onChange(next);
  };

  // Xóa nhóm
  const handleRemoveGroup = (groupIndex: number) => {
    onChange(optionGroups.filter((_, idx) => idx !== groupIndex));
  };

  // Thêm một option item vào nhóm
  const handleAddItem = (groupIndex: number) => {
    const group = optionGroups[groupIndex];
    const newItem: DishOptionItem = {
      id: `opt_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`,
      name: '',
      extraPrice: 0,
      isDefault: group.items.length === 0,
      isAvailable: true,
    };
    const nextItems = [...group.items, newItem];
    const isSingleChoice = (group.maxSelections ?? 1) === 1;
    const nextMaxSelections =
      !isSingleChoice && nextItems.length > (group.maxSelections ?? 1)
        ? nextItems.length
        : group.maxSelections;

    handleUpdateGroup(groupIndex, {
      items: nextItems,
      maxSelections: nextMaxSelections,
    });
  };

  // Cập nhật thông tin option item
  const handleUpdateItem = (
    groupIndex: number,
    itemIndex: number,
    updates: Partial<DishOptionItem>
  ) => {
    const group = optionGroups[groupIndex];
    const nextItems = [...group.items];
    const currentItem = nextItems[itemIndex];
    const isSingleChoice = (group.maxSelections ?? 1) === 1;

    // Nếu chọn isDefault trong nhóm Single-choice ((maxSelections ?? 1) === 1), bỏ default của các item khác
    if (updates.isDefault && isSingleChoice) {
      nextItems.forEach((it, idx) => {
        nextItems[idx] = { ...it, isDefault: idx === itemIndex };
      });
      nextItems[itemIndex] = { ...nextItems[itemIndex], ...updates, isDefault: true };
    } else {
      nextItems[itemIndex] = { ...currentItem, ...updates };
    }

    handleUpdateGroup(groupIndex, { items: nextItems });
  };

  // Xóa option item
  const handleRemoveItem = (groupIndex: number, itemIndex: number) => {
    const group = optionGroups[groupIndex];
    const nextItems = group.items.filter((_, idx) => idx !== itemIndex);
    handleUpdateGroup(groupIndex, { items: nextItems });
  };

  return (
    <div className="space-y-4">
      {/* Header gọn gàng & Nút thêm nhóm */}
      <div className="flex items-center justify-between pb-2.5 border-b border-ops-border">
        <span className="font-mono text-xs font-bold uppercase tracking-wider text-ops-ink flex items-center gap-1.5">
          <Layers className="w-4 h-4 text-ops-brand" />
          Nhóm Tùy Chọn &amp; Topping ({optionGroups.length})
        </span>

        <button
          type="button"
          onClick={handleAddGroup}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-ops-brand/10 hover:bg-ops-brand/20 text-ops-brand rounded-lg text-xs font-mono font-bold transition-all cursor-pointer border border-ops-brand/20 shrink-0 whitespace-nowrap shadow-2xs"
        >
          <Plus className="w-3.5 h-3.5" />
          <span>Thêm nhóm tùy chọn</span>
        </button>
      </div>

      {/* Trạng thái chưa có nhóm tùy chọn nào */}
      {optionGroups.length === 0 ? (
        <div className="p-6 text-center rounded-xl border border-dashed border-ops-border bg-ops-bg space-y-1.5">
          <Layers className="w-7 h-7 text-ops-muted mx-auto" />
          <p className="text-xs font-semibold text-ops-ink">
            Chưa có nhóm tùy chọn nào
          </p>
          <p className="text-xs text-ops-muted">
            Bấm <strong>&quot;Thêm nhóm tùy chọn&quot;</strong> để tạo kích cỡ, mức cay hoặc topping.
          </p>
        </div>
      ) : (
        <div className="space-y-4">
          {optionGroups.map((group, groupIdx) => {
            const isSingleChoice = (group.maxSelections ?? 1) === 1;

            return (
              <div
                key={group.id || groupIdx}
                className="p-4 rounded-xl border border-ops-border bg-ops-bg space-y-3.5 relative shadow-2xs"
              >
                {/* Dòng tiêu đề nhóm & Xóa nhóm */}
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div className="flex-1 flex flex-col sm:flex-row sm:items-center gap-2">
                    <span className="font-mono text-xs font-bold text-ops-muted shrink-0">
                      #{groupIdx + 1}.
                    </span>
                    <input
                      type="text"
                      value={group.name}
                      onChange={(e) =>
                        handleUpdateGroup(groupIdx, { name: e.target.value })
                      }
                      placeholder="Ví dụ: Kích Cỡ, Mức Cay, Topping Thêm..."
                      className="flex-1 p-2 bg-white border border-ops-border rounded-lg text-xs font-semibold text-ops-ink focus:outline-none focus:border-ops-brand"
                    />
                  </div>

                  <div className="flex items-center gap-2 shrink-0">
                    <button
                      type="button"
                      onClick={() => handleRemoveGroup(groupIdx)}
                      className="p-1.5 text-ops-muted hover:text-rose-600 hover:bg-rose-50 rounded-lg transition-colors cursor-pointer"
                      title="Xóa nhóm này"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                </div>

                {/* Cấu hình bắt buộc / chọn 1 hay nhiều */}
                <div className="flex flex-wrap items-center justify-between gap-3 text-xs bg-white p-2.5 rounded-lg border border-ops-border shadow-2xs">
                  {/* Bắt buộc chọn - Custom Toggle Switch */}
                  <label className="flex items-center gap-2.5 cursor-pointer select-none">
                    <button
                      type="button"
                      role="switch"
                      aria-checked={group.isRequired}
                      onClick={() => {
                        const next = !group.isRequired;
                        handleUpdateGroup(groupIdx, {
                          isRequired: next,
                          minSelections: next ? 1 : 0,
                        });
                      }}
                      className={`w-9 h-5 flex items-center rounded-full p-0.5 transition-colors cursor-pointer ${
                        group.isRequired ? 'bg-ops-brand' : 'bg-stone-300'
                      }`}
                    >
                      <div
                        className={`bg-white w-4 h-4 rounded-full shadow-xs transform transition-transform ${
                          group.isRequired ? 'translate-x-4' : 'translate-x-0'
                        }`}
                      />
                    </button>
                    <span className="font-semibold text-ops-ink text-xs">
                      Bắt buộc chọn
                    </span>
                  </label>

                  {/* Kiểu lựa chọn: Chọn 1 hay Chọn nhiều - Custom Segmented Control */}
                  <div className="inline-flex items-center bg-stone-100 p-0.5 rounded-lg border border-ops-border">
                    <button
                      type="button"
                      onClick={() => {
                        let hasDefault = false;
                        const normalizedItems = group.items.map((it) => {
                          if (it.isDefault) {
                            if (!hasDefault) {
                              hasDefault = true;
                              return it;
                            }
                            return { ...it, isDefault: false };
                          }
                          return it;
                        });
                        handleUpdateGroup(groupIdx, {
                          maxSelections: 1,
                          minSelections: group.isRequired ? 1 : 0,
                          items: normalizedItems,
                        });
                      }}
                      className={`px-3 py-1 text-xs rounded-md transition-all cursor-pointer ${
                        isSingleChoice
                          ? 'bg-white text-ops-ink font-bold shadow-2xs border border-ops-border'
                          : 'text-ops-muted hover:text-ops-ink font-medium'
                      }`}
                    >
                      Chọn 1 duy nhất
                    </button>
                    <button
                      type="button"
                      onClick={() =>
                        handleUpdateGroup(groupIdx, {
                          maxSelections: Math.max(5, group.items.length),
                          minSelections: group.isRequired ? 1 : 0,
                        })
                      }
                      className={`px-3 py-1 text-xs rounded-md transition-all cursor-pointer ${
                        !isSingleChoice
                          ? 'bg-white text-ops-ink font-bold shadow-2xs border border-ops-border'
                          : 'text-ops-muted hover:text-ops-ink font-medium'
                      }`}
                    >
                      Chọn nhiều (Topping)
                    </button>
                  </div>
                </div>

                {/* Danh sách các Tùy chọn con (Option Items) */}
                <div className="space-y-2 pt-1">
                  <div className="text-xs font-mono uppercase font-bold text-ops-muted flex items-center justify-between">
                    <span>Lựa chọn con &amp; Giá phụ thu:</span>
                    {group.items.length === 0 && (
                      <span className="text-rose-600 flex items-center gap-1">
                        <AlertCircle className="w-3.5 h-3.5" />
                        Nhóm cần ít nhất 1 lựa chọn
                      </span>
                    )}
                  </div>

                  <div className="space-y-1.5">
                    {group.items.map((item, itemIdx) => (
                      <div
                        key={item.id || itemIdx}
                        className="flex flex-col sm:flex-row sm:items-center gap-2 p-2 bg-white rounded-lg border border-ops-border shadow-2xs"
                      >
                        {/* Tên lựa chọn */}
                        <div className="flex-1">
                          <input
                            type="text"
                            value={item.name}
                            onChange={(e) =>
                              handleUpdateItem(groupIdx, itemIdx, { name: e.target.value })
                            }
                            placeholder="Tên lựa chọn (e.g. Size Vừa, Thêm Sốt Nấm...)"
                            className="w-full p-1.5 bg-ops-bg border border-ops-border rounded-lg text-xs text-ops-ink focus:outline-none focus:bg-white focus:border-ops-brand font-medium transition-colors"
                          />
                        </div>

                        {/* Giá phụ thu (+ VND) */}
                        <div className="w-full sm:w-32 flex items-center gap-1 shrink-0">
                          <span className="text-xs text-ops-muted font-bold shrink-0">+</span>
                          <input
                            type="number"
                            min="0"
                            step="1000"
                            value={item.extraPrice}
                            onChange={(e) => {
                              const v = parseInt(e.target.value || '0', 10);
                              handleUpdateItem(groupIdx, itemIdx, {
                                extraPrice: Number.isNaN(v) ? 0 : Math.max(0, v),
                              });
                            }}
                            placeholder="0"
                            className="w-full p-1.5 bg-ops-bg border border-ops-border rounded-lg text-xs font-mono font-bold text-ops-ink focus:outline-none focus:bg-white focus:border-ops-brand text-right transition-colors"
                          />
                          <span className="text-xs text-ops-muted font-mono shrink-0">đ</span>
                        </div>

                        {/* Nút Mặc định (Fixed-width Chip Badge tránh layout shift) */}
                        <button
                          type="button"
                          onClick={() => {
                            const nextVal = !item.isDefault;
                            handleUpdateItem(groupIdx, itemIdx, { isDefault: nextVal });
                          }}
                          title="Tự động chọn sẵn khi khách mở món"
                          className={`w-[88px] h-[30px] inline-flex items-center justify-center gap-1 px-2 rounded-lg text-xs font-mono font-semibold transition-all cursor-pointer border shrink-0 select-none ${
                            item.isDefault
                              ? 'bg-ops-brand text-white border-ops-brand shadow-2xs'
                              : 'bg-ops-bg text-ops-muted border-ops-border hover:bg-stone-100 hover:text-ops-ink'
                          }`}
                        >
                          {item.isDefault && <Check className="w-3 h-3 stroke-[3] shrink-0" />}
                          <span>Mặc định</span>
                        </button>

                        {/* Xóa item */}
                        <button
                          type="button"
                          onClick={() => handleRemoveItem(groupIdx, itemIdx)}
                          className="p-1.5 text-ops-muted hover:text-rose-600 hover:bg-rose-50 rounded-lg cursor-pointer transition-colors shrink-0"
                          title="Xóa lựa chọn này"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    ))}
                  </div>

                  {/* Nút thêm lựa chọn con (Dashed Button Đồng Bộ) */}
                  <button
                    type="button"
                    onClick={() => handleAddItem(groupIdx)}
                    className="w-full py-2 px-3 border border-dashed border-ops-border hover:border-ops-brand hover:bg-ops-brand/5 text-ops-muted hover:text-ops-brand rounded-lg text-xs font-semibold flex items-center justify-center gap-1.5 transition-all cursor-pointer group mt-1"
                  >
                    <Plus className="w-3.5 h-3.5 text-ops-muted group-hover:text-ops-brand" />
                    <span>Thêm lựa chọn con vào nhóm</span>
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
