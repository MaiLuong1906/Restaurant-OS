import { create } from 'zustand';

export type ToastVariant = 'success' | 'error' | 'warning' | 'info';

export interface ToastAction {
  label: string;
  onClick: () => void;
}

export interface ToastItem {
  id: string;
  message: string;
  title?: string;
  variant: ToastVariant;
  duration: number;
  action?: ToastAction;
}

export interface ShowToastOptions {
  id?: string;
  title?: string;
  variant?: ToastVariant;
  duration?: number;
  action?: ToastAction;
}

interface ToastState {
  toasts: ToastItem[];
  show: (message: string, options?: ShowToastOptions) => string;
  dismiss: (id: string) => void;
  clearAll: () => void;
}

const DEFAULT_DURATION: Record<ToastVariant, number> = {
  success: 3500,
  info: 3500,
  warning: 4500,
  error: 5000,
};

const timers = new Map<string, ReturnType<typeof setTimeout>>();

function clearTimer(id: string) {
  const existing = timers.get(id);
  if (existing) {
    clearTimeout(existing);
    timers.delete(id);
  }
}

export const useToastStore = create<ToastState>((set, get) => ({
  toasts: [],

  show: (message, options = {}) => {
    const cleanMessage = message.trim();
    if (!cleanMessage) return '';

    const variant: ToastVariant = options.variant ?? 'info';
    const id = options.id ?? `toast-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    const duration = options.duration ?? (options.action ? 5000 : DEFAULT_DURATION[variant]);

    clearTimer(id);

    const item: ToastItem = {
      id,
      message: cleanMessage,
      title: options.title,
      variant,
      duration,
      action: options.action,
    };

    set((state) => {
      const filtered = state.toasts.filter((t) => t.id !== id);
      // Giới hạn tối đa 3 toast cùng lúc để tránh che màn hình
      const next = [...filtered, item].slice(-3);
      return { toasts: next };
    });

    if (duration > 0) {
      const handle = setTimeout(() => {
        timers.delete(id);
        get().dismiss(id);
      }, duration);
      timers.set(id, handle);
    }

    return id;
  },

  dismiss: (id) => {
    clearTimer(id);
    set((state) => ({
      toasts: state.toasts.filter((t) => t.id !== id),
    }));
  },

  clearAll: () => {
    timers.forEach((handle) => clearTimeout(handle));
    timers.clear();
    set({ toasts: [] });
  },
}));

export const toast = {
  show: (message: string, options?: ShowToastOptions) =>
    useToastStore.getState().show(message, options),
  success: (message: string, options?: Omit<ShowToastOptions, 'variant'>) =>
    useToastStore.getState().show(message, { ...options, variant: 'success' }),
  error: (message: string, options?: Omit<ShowToastOptions, 'variant'>) =>
    useToastStore.getState().show(message, { ...options, variant: 'error' }),
  warning: (message: string, options?: Omit<ShowToastOptions, 'variant'>) =>
    useToastStore.getState().show(message, { ...options, variant: 'warning' }),
  info: (message: string, options?: Omit<ShowToastOptions, 'variant'>) =>
    useToastStore.getState().show(message, { ...options, variant: 'info' }),
  dismiss: (id: string) => useToastStore.getState().dismiss(id),
};
