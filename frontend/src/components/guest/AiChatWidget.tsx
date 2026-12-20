'use client';

import * as React from 'react';
import Link from 'next/link';
import { MessageCircle, X, Send, Calendar, Users, Clock, Tag, ThumbsUp, ThumbsDown, MapPin, RotateCcw } from 'lucide-react';
import {
  ChatMessage,
  DishCardData,
  BookingCardData,
  VoucherCardData,
  LocationCardData,
  ChatStreamEvent,
} from '../../lib/ai-chat-contract';
import {
  createNewSessionId,
  getAiChatService,
  getOrCreateSessionId,
  resetAiChatSession,
} from '../../lib/ai-chat-client';
import { FALLBACK_DISH_IMAGE } from '../../lib/customer-menu-data';
import { formatVnd } from '../../lib/formatMoney';

function LanternAvatar() {
  return (
    <span className="w-9 h-9 rounded-full bg-[#8C1D2C]/90 border border-[#ffebd7]/25 inline-flex items-center justify-center shrink-0 shadow-xs">
      <svg viewBox="0 0 24 24" className="w-4 h-4 text-[#f6efe6]" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
        <path d="M12 2v3M9 5h6M7 9.5C7 6.8 9.2 5 12 5s5 1.8 5 4.5v4c0 2.7-2.2 4.5-5 4.5s-5-1.8-5-4.5v-4z" />
        <path d="M10 18v3M14 18v3M12 18v4" strokeLinecap="round" />
      </svg>
    </span>
  );
}

function DishBubbleCard({ dish }: { dish: DishCardData }) {
  const [imgSrc, setImgSrc] = React.useState(dish.imageUrl || FALLBACK_DISH_IMAGE);
  const [hasFallback, setHasFallback] = React.useState(false);

  const handleError = () => {
    if (!hasFallback) {
      setHasFallback(true);
      setImgSrc(FALLBACK_DISH_IMAGE);
    }
  };

  return (
    <div className="mt-2 bg-[#1a100c]/85 rounded-xl border border-[#ffebd7]/15 overflow-hidden shadow-xs flex flex-col">
      <div className="relative aspect-16/9 w-full bg-[#140d0a] overflow-hidden">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={imgSrc}
          alt={dish.name}
          onError={handleError}
          className="w-full h-full object-cover"
          loading="lazy"
        />
        {dish.badge && (
          <span className="absolute top-2 left-2 px-2 py-0.5 rounded bg-[#8C1D2C] text-[#f6efe6] text-[10px] font-semibold">
            {dish.badge}
          </span>
        )}
      </div>
      <div className="p-3 flex-1 flex flex-col justify-between">
        <div>
          <h4 className="text-xs sm:text-sm font-bold text-[#f6efe6] line-clamp-1">{dish.name}</h4>
          <p className="mt-0.5 text-[11px] text-[#f6efe6]/75 line-clamp-2 leading-relaxed">
            {dish.description}
          </p>
        </div>
        <div className="mt-2.5 pt-2 border-t border-[#ffebd7]/15 flex items-center justify-between gap-2">
          <span className="text-xs font-bold text-[#f0a9a0] ops-nums">{formatVnd(dish.price)}</span>
          <Link
            href="/menu"
            className="inline-flex items-center justify-center min-h-[36px] px-3 py-1.5 rounded-lg border border-[#ffebd7]/20 bg-[#fff0e1]/10 hover:bg-[#8C1D2C] hover:border-[#8C1D2C] text-[11px] font-semibold text-[#f6efe6] transition-colors active:scale-[0.98]"
          >
            Xem món
          </Link>
        </div>
      </div>
    </div>
  );
}

function BookingBubbleCard({ booking }: { booking: BookingCardData }) {
  return (
    <div className="mt-2 p-3 bg-[#1a100c]/85 rounded-xl border border-[#ffebd7]/15 shadow-xs space-y-2">
      <div className="flex items-center justify-between border-b border-[#ffebd7]/15 pb-1.5">
        <span className="text-xs font-bold text-[#f0a9a0]">
          {booking.bookingCode ? `Mã Đặt Bàn: ${booking.bookingCode}` : 'Thông Tin Đặt Bàn'}
        </span>
        {booking.isSample && (
          <span className="px-1.5 py-0.5 rounded text-[10px] font-semibold bg-[#fff0e1]/10 text-[#f6efe6]/75">
            Dữ liệu mẫu demo
          </span>
        )}
      </div>
      <div className="grid grid-cols-2 gap-2 text-xs text-[#f6efe6]">
        <div className="flex items-center gap-1.5">
          <Calendar className="w-3.5 h-3.5 text-[#f0a9a0]" />
          <span>{booking.date}</span>
        </div>
        <div className="flex items-center gap-1.5">
          <Clock className="w-3.5 h-3.5 text-[#f0a9a0]" />
          <span>{booking.time}</span>
        </div>
        <div className="flex items-center gap-1.5 col-span-2">
          <Users className="w-3.5 h-3.5 text-[#f0a9a0]" />
          <span>Số lượng: {booking.partySize} khách</span>
        </div>
      </div>
      <div className="pt-1 text-[11px] text-[#f6efe6]/75 flex items-center justify-between">
        <span>Trạng thái: {booking.status}</span>
        {booking.tableId && <span>Bàn: {booking.tableId}</span>}
        {booking.note && <span className="italic">{booking.note}</span>}
      </div>
    </div>
  );
}

function LocationBubbleCard({ location }: { location: LocationCardData }) {
  return (
    <div className="mt-2 w-full rounded-[8px] border border-[#E9E4DC] bg-white p-3 text-[#141210] shadow-sm">
      <div className="flex items-start gap-2.5">
        <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[#8C1D2C]/10 text-[#8C1D2C]">
          <MapPin className="h-4 w-4" />
        </div>
        <div className="min-w-0 flex-1">
          <div className="text-sm font-bold text-[#141210]">{location.name}</div>
          <div className="mt-0.5 text-xs text-[#7A6A58] break-words">{location.address}</div>
        </div>
      </div>
      <a
        href={location.mapsUrl}
        target="_blank"
        rel="noopener noreferrer"
        className="mt-2.5 inline-flex min-h-[48px] w-full items-center justify-center gap-1.5 rounded-[8px] bg-[#8C1D2C] px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-[#6F1623]"
      >
        <MapPin className="h-4 w-4" />
        Chỉ đường
      </a>
    </div>
  );
}

function VoucherBubbleCard({ voucher }: { voucher: VoucherCardData }) {
  return (
    <div className="mt-2 p-3 bg-[#1a100c]/85 rounded-xl border border-[#ffebd7]/15 shadow-xs space-y-2">
      <div className="flex items-center justify-between border-b border-[#ffebd7]/15 pb-1.5">
        <div className="flex items-center gap-1.5 text-xs font-bold text-[#f0a9a0]">
          <Tag className="w-3.5 h-3.5" />
          <span>{voucher.code}</span>
        </div>
        {voucher.isSample && (
          <span className="px-1.5 py-0.5 rounded text-[10px] font-semibold bg-[#fff0e1]/10 text-[#f6efe6]/75">
            Dữ liệu mẫu demo
          </span>
        )}
      </div>
      <div>
        <h4 className="text-xs font-bold text-[#f6efe6]">{voucher.title}</h4>
        <p className="mt-0.5 text-xs font-semibold text-[#f0a9a0]">{voucher.discountText}</p>
        <p className="mt-1 text-[11px] text-[#f6efe6]/75 leading-relaxed">{voucher.conditions}</p>
      </div>
      <div className="pt-1 border-t border-[#ffebd7]/10 text-[10px] text-[#f6efe6]/65">
        Hạn sử dụng: {voucher.validUntil}
      </div>
    </div>
  );
}

const DEFAULT_AI_CHAT_URL = 'http://localhost:8000/api/v1/chat';

export interface AiFeedbackPayload {
  session_id: string;
  message_id: string;
  rating: 1 | 5;
  note: string | null;
}

export function getAiFeedbackUrl(chatUrl?: string): string {
  const baseUrl = (chatUrl ?? process.env.NEXT_PUBLIC_AI_CHAT_URL ?? DEFAULT_AI_CHAT_URL).replace(
    /\/+$/,
    ''
  );
  if (baseUrl.endsWith('/feedback')) {
    return baseUrl;
  }
  return `${baseUrl}/feedback`;
}

function hash32Hex(input: string, seed: number): string {
  let h = seed >>> 0;
  for (let i = 0; i < input.length; i += 1) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h.toString(16).padStart(8, '0');
}

export function buildFeedbackMessageId(sessionId: string, messageIndex: number): string {
  const key = `${sessionId}:${messageIndex}`;
  const hex =
    hash32Hex(key, 0x811c9dc5) +
    hash32Hex(key, 0x9e3779b1) +
    hash32Hex(key, 0x85ebca6b) +
    hash32Hex(key, 0xc2b2ae35);
  const variant = ((parseInt(hex.slice(16, 18), 16) & 0x3f) | 0x80)
    .toString(16)
    .padStart(2, '0');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-4${hex.slice(13, 16)}-${variant}${hex.slice(18, 20)}-${hex.slice(20, 32)}`;
}

export function shouldShowFeedbackControls(
  role: ChatMessage['role'],
  isThinking: boolean
): boolean {
  return role === 'assistant' && !isThinking;
}

export async function submitAiFeedback(params: {
  sessionId: string;
  messageIndex: number;
  rating: 1 | 5;
  note?: string | null;
  chatUrl?: string;
}): Promise<boolean> {
  const trimmedNote = params.note?.trim() ?? '';
  const payload: AiFeedbackPayload = {
    session_id: params.sessionId,
    message_id: buildFeedbackMessageId(params.sessionId, params.messageIndex),
    rating: params.rating,
    note: trimmedNote.length > 0 ? trimmedNote : null,
  };

  try {
    const response = await fetch(getAiFeedbackUrl(params.chatUrl), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(payload),
    });

    if (!response.ok) {
      console.error(`[AiChatWidget] Feedback request failed with status ${response.status}`);
      return false;
    }

    return true;
  } catch (err) {
    console.error('[AiChatWidget] Failed to submit feedback:', err);
    return false;
  }
}

type MessageFeedbackState = {
  status: 'idle' | 'note_open' | 'submitting' | 'submitted' | 'error';
  rating?: 1 | 5;
  note: string;
};

const QUICK_BOOKING_TIMES = ['18:00', '19:00', '20:00'];
const QUICK_BOOKING_SIZES = ['2 người', '4 người', '6 người'];

function renderInlineMarkdown(text: string): React.ReactNode[] {
  const parts: React.ReactNode[] = [];
  const regex = /(\*\*[^*]+\*\*|`[^`]+`|\*[^*]+\*)/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let key = 0;
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      parts.push(text.slice(lastIndex, match.index));
    }
    const token = match[0];
    if (token.startsWith('**') && token.endsWith('**')) {
      parts.push(
        <strong key={key++} className="font-semibold text-[#fff7ed]">
          {token.slice(2, -2)}
        </strong>
      );
    } else if (token.startsWith('`') && token.endsWith('`')) {
      parts.push(
        <code key={key++} className="px-1 py-0.5 rounded bg-[#fff0e1]/10 text-[11px] font-mono">
          {token.slice(1, -1)}
        </code>
      );
    } else if (token.startsWith('*') && token.endsWith('*')) {
      parts.push(
        <em key={key++} className="italic">
          {token.slice(1, -1)}
        </em>
      );
    }
    lastIndex = regex.lastIndex;
  }
  if (lastIndex < text.length) {
    parts.push(text.slice(lastIndex));
  }
  return parts;
}

function renderChatMarkdown(text: string): React.ReactNode {
  const lines = text.split('\n');
  const blocks: React.ReactNode[] = [];
  let i = 0;
  let key = 0;

  while (i < lines.length) {
    const line = lines[i];

    // Markdown table: | col1 | col2 |
    if (line.trim().startsWith('|') && line.trim().endsWith('|')) {
      const tableLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith('|') && lines[i].trim().endsWith('|')) {
        tableLines.push(lines[i].trim());
        i++;
      }
      const rows = tableLines
        .filter((l) => !/^\|[\s:-]+\|$/.test(l.replace(/\|/g, '|').replace(/[^|\s:-]/g, 'x')) && !/^\|(\s*:?-+:?\s*\|)+$/.test(l))
        .map((l) =>
          l
            .slice(1, -1)
            .split('|')
            .map((c) => c.trim())
        );
      if (rows.length > 0) {
        const [header, ...body] = rows;
        blocks.push(
          <div key={key++} className="my-1.5 overflow-x-auto rounded-lg border border-[#ffebd7]/15">
            <table className="w-full text-left text-xs border-collapse">
              <thead>
                <tr className="bg-[#fff0e1]/10 border-b border-[#ffebd7]/15">
                  {header.map((cell, ci) => (
                    <th key={ci} className="px-2 py-1.5 font-semibold text-[#f0a9a0]">
                      {renderInlineMarkdown(cell)}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {body.map((row, ri) => (
                  <tr key={ri} className="border-b border-[#ffebd7]/10 last:border-b-0">
                    {row.map((cell, ci) => (
                      <td key={ci} className="px-2 py-1 text-[#f6efe6]/90">
                        {renderInlineMarkdown(cell)}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        );
      }
      continue;
    }

    // Bullet list
    if (/^\s*[-*•]\s+/.test(line)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*[-*•]\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*[-*•]\s+/, ''));
        i++;
      }
      blocks.push(
        <ul key={key++} className="my-1 pl-4 list-disc space-y-0.5">
          {items.map((item, idx) => (
            <li key={idx}>{renderInlineMarkdown(item)}</li>
          ))}
        </ul>
      );
      continue;
    }

    // Numbered list
    if (/^\s*\d+\.\s+/.test(line)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*\d+\.\s+/, ''));
        i++;
      }
      blocks.push(
        <ol key={key++} className="my-1 pl-4 list-decimal space-y-0.5">
          {items.map((item, idx) => (
            <li key={idx}>{renderInlineMarkdown(item)}</li>
          ))}
        </ol>
      );
      continue;
    }

    if (line.trim() === '') {
      blocks.push(<div key={key++} className="h-1.5" />);
      i++;
      continue;
    }

    blocks.push(
      <p key={key++} className="leading-relaxed">
        {renderInlineMarkdown(line)}
      </p>
    );
    i++;
  }

  return <div className="space-y-0.5">{blocks}</div>;
}

export function AiChatWidget() {
  const [isOpen, setIsOpen] = React.useState(false);
  const [inputValue, setInputValue] = React.useState('');
  const [isThinking, setIsThinking] = React.useState(false);
  const [sessionId, setSessionId] = React.useState('');
  const [feedbackByMsgId, setFeedbackByMsgId] = React.useState<
    Record<string, MessageFeedbackState>
  >({});
  const [dragY, setDragY] = React.useState(0);
  const [viewportBottomOffset, setViewportBottomOffset] = React.useState(0);
  const [showBookingQuickForm, setShowBookingQuickForm] = React.useState(false);
  const [quickTime, setQuickTime] = React.useState('19:00');
  const [quickSize, setQuickSize] = React.useState('2 người');

  const [messages, setMessages] = React.useState<ChatMessage[]>([
    {
      id: 'msg-1',
      role: 'assistant',
      text: 'Xin chào quý khách! Em là Trợ lý ẩm thực Phố Cổ. Em có thể hỗ trợ quý khách đặt bàn, gợi ý món ngon và thông tin về quán.',
    },
  ]);

  const isOpenRef = React.useRef(isOpen);
  isOpenRef.current = isOpen;

  const dragStartYRef = React.useRef<number | null>(null);
  const panelRef = React.useRef<HTMLDivElement>(null);
  const inputRef = React.useRef<HTMLInputElement>(null);
  const messagesEndRef = React.useRef<HTMLDivElement>(null);

  const suggestionChips = [
    'Đặt bàn tối nay',
    'Gợi ý món cho 2 người',
    'Món chay có gì?',
    'Voucher hôm nay',
  ];

  React.useEffect(() => {
    const activeSessionId = getOrCreateSessionId();
    setSessionId(activeSessionId);
    const handlePageHide = (event: PageTransitionEvent) => {
      // Tải lại/đóng trang: xóa trạng thái phía AI của phiên cũ.
      // Trang được khôi phục từ bộ nhớ quay lại (persisted) thì giữ nguyên.
      if (!event.persisted) {
        void resetAiChatSession(activeSessionId);
      }
    };
    window.addEventListener('pagehide', handlePageHide);
    return () => window.removeEventListener('pagehide', handlePageHide);
  }, []);

  const handleNewSession = React.useCallback(() => {
    if (isThinking) return;
    const oldSessionId = sessionId || getOrCreateSessionId();
    void resetAiChatSession(oldSessionId);
    setSessionId(createNewSessionId());
    setMessages([
      {
        id: 'msg-1',
        role: 'assistant',
        text: 'Xin chào quý khách! Em là Trợ lý ẩm thực Phố Cổ. Em có thể hỗ trợ quý khách đặt bàn, gợi ý món ngon và thông tin về quán.',
      },
    ]);
    setInputValue('');
    setFeedbackByMsgId({});
    setShowBookingQuickForm(false);
    setQuickTime('19:00');
    setQuickSize('2 người');
  }, [isThinking, sessionId]);

  // Lock background scroll on mobile when sheet is open + track visualViewport for virtual keyboard
  React.useEffect(() => {
    const root = document.documentElement;
    if (isOpen && window.innerWidth < 640) {
      root.classList.add('chat-sheet-open');
    } else {
      root.classList.remove('chat-sheet-open');
    }

    const vv = window.visualViewport;
    if (!isOpen || !vv) {
      setViewportBottomOffset(0);
      return () => root.classList.remove('chat-sheet-open');
    }

    const onResize = () => {
      const offset = Math.max(0, window.innerHeight - vv.height - vv.offsetTop);
      setViewportBottomOffset(offset);
    };
    onResize();
    vv.addEventListener('resize', onResize);
    return () => {
      vv.removeEventListener('resize', onResize);
      root.classList.remove('chat-sheet-open');
    };
  }, [isOpen]);

  // Apply inert when closed & focus input on open
  React.useEffect(() => {
    const el = panelRef.current;
    if (el) {
      if (isOpen) {
        el.removeAttribute('inert');
      } else {
        el.setAttribute('inert', '');
      }
    }
    if (isOpen) {
      const timer = setTimeout(() => {
        inputRef.current?.focus();
      }, 150);
      return () => clearTimeout(timer);
    }
    setDragY(0);
    return undefined;
  }, [isOpen]);

  const sendMessage = React.useCallback(
    (text: string) => {
      const trimmed = text.trim();
      if (!trimmed || isThinking) return;

      const userMsg: ChatMessage = {
        id: `user-${Date.now()}`,
        role: 'user',
        text: trimmed,
      };

      setMessages((prev) => [...prev, userMsg]);
      setInputValue('');
      setShowBookingQuickForm(false);
      setIsThinking(true);

      const assistantMsgId = `asst-${Date.now()}`;
      let textAccumulator = '';
      const cardsAccumulator: NonNullable<ChatMessage['cards']> = [];

      const service = getAiChatService();
      service.sendMessage({
        sessionId: sessionId || getOrCreateSessionId(),
        message: trimmed,
        onEvent: (event: ChatStreamEvent) => {
          if (event.type === 'text') {
            textAccumulator += event.text;
          } else if (event.type === 'dish_card') {
            cardsAccumulator.push({ type: 'dish', data: event.dish });
          } else if (event.type === 'booking_card') {
            cardsAccumulator.push({ type: 'booking', data: event.booking });
          } else if (event.type === 'voucher_card') {
            cardsAccumulator.push({ type: 'voucher', data: event.voucher });
          } else if (event.type === 'location_card') {
            cardsAccumulator.push({ type: 'location', data: event.location });
          } else if (event.type === 'error') {
            textAccumulator = event.message;
          }

          setMessages((prev) => {
            const existingIdx = prev.findIndex((m) => m.id === assistantMsgId);
            const updatedMsg: ChatMessage = {
              id: assistantMsgId,
              role: 'assistant',
              text: textAccumulator,
              cards: [...cardsAccumulator],
            };
            if (existingIdx >= 0) {
              const copy = [...prev];
              copy[existingIdx] = updatedMsg;
              return copy;
            }
            return [...prev, updatedMsg];
          });
        },
        onError: (err) => {
          setIsThinking(false);
          const errorMsg: ChatMessage = {
            id: `err-${Date.now()}`,
            role: 'assistant',
            text:
              err.message ||
              'Hệ thống trợ lý AI đang tạm gián đoạn. Quý khách vui lòng thử lại sau ít phút.',
          };
          setMessages((prev) => [...prev, errorMsg]);
        },
        onDone: () => {
          setIsThinking(false);
        },
      });
    },
    [isThinking, sessionId]
  );

  React.useEffect(() => {
    const handleOpenBooking = () => {
      const wasOpen = isOpenRef.current;
      setIsOpen(true);
      if (!wasOpen) {
        sendMessage('Đặt bàn tối nay');
      }
    };
    window.addEventListener('phoco:open-booking', handleOpenBooking);
    return () => {
      window.removeEventListener('phoco:open-booking', handleOpenBooking);
    };
  }, [sendMessage]);

  React.useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        setIsOpen(false);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen]);

  React.useEffect(() => {
    if (isOpen) {
      messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
    }
  }, [messages, isThinking, isOpen]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    sendMessage(inputValue);
  };

  const handleThumbsUp = React.useCallback(
    async (msgId: string, msgIndex: number) => {
      const current = feedbackByMsgId[msgId];
      if (current?.status === 'submitting' || current?.status === 'submitted') return;

      const activeSessionId = sessionId || getOrCreateSessionId();
      setFeedbackByMsgId((prev) => ({
        ...prev,
        [msgId]: { status: 'submitting', rating: 5, note: '' },
      }));

      const ok = await submitAiFeedback({
        sessionId: activeSessionId,
        messageIndex: msgIndex,
        rating: 5,
      });

      setFeedbackByMsgId((prev) => ({
        ...prev,
        [msgId]: { status: ok ? 'submitted' : 'error', rating: 5, note: '' },
      }));
    },
    [feedbackByMsgId, sessionId]
  );

  const handleThumbsDownClick = React.useCallback((msgId: string) => {
    setFeedbackByMsgId((prev) => {
      const current = prev[msgId];
      if (current?.status === 'submitting' || current?.status === 'submitted') {
        return prev;
      }
      return {
        ...prev,
        [msgId]: {
          status: 'note_open',
          rating: 1,
          note: current?.note ?? '',
        },
      };
    });
  }, []);

  const handleFeedbackNoteChange = React.useCallback((msgId: string, note: string) => {
    setFeedbackByMsgId((prev) => ({
      ...prev,
      [msgId]: {
        status: prev[msgId]?.status ?? 'note_open',
        rating: 1,
        note,
      },
    }));
  }, []);

  const handleSubmitThumbsDown = React.useCallback(
    async (msgId: string, msgIndex: number) => {
      const current = feedbackByMsgId[msgId];
      if (current?.status === 'submitting' || current?.status === 'submitted') return;

      const activeSessionId = sessionId || getOrCreateSessionId();
      const noteValue = current?.note ?? '';

      setFeedbackByMsgId((prev) => ({
        ...prev,
        [msgId]: { status: 'submitting', rating: 1, note: noteValue },
      }));

      const ok = await submitAiFeedback({
        sessionId: activeSessionId,
        messageIndex: msgIndex,
        rating: 1,
        note: noteValue,
      });

      setFeedbackByMsgId((prev) => ({
        ...prev,
        [msgId]: { status: ok ? 'submitted' : 'error', rating: 1, note: noteValue },
      }));
    },
    [feedbackByMsgId, sessionId]
  );

  // Mobile sheet drag-to-dismiss handlers (>120px closes)
  const handleDragPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    dragStartYRef.current = e.clientY;
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handleDragPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (dragStartYRef.current === null) return;
    const delta = Math.max(0, e.clientY - dragStartYRef.current);
    setDragY(delta);
  };

  const handleDragPointerUp = () => {
    if (dragStartYRef.current === null) return;
    dragStartYRef.current = null;
    if (dragY > 120) {
      setIsOpen(false);
    }
    setDragY(0);
  };

  const hasUserSentMessage = messages.some((m) => m.role === 'user');

  return (
    <>
      {/* Morphing FAB Trigger (Desktop: serves as the sole close button when open; Mobile: hides when sheet open) */}
      <button
        type="button"
        onClick={() => setIsOpen((prev) => !prev)}
        aria-label={isOpen ? 'Đóng trợ lý' : 'Mở trợ lý ẩm thực Phố Cổ'}
        aria-expanded={isOpen}
        aria-haspopup="dialog"
        className={`chat-fab fixed bottom-6 right-6 z-[65] w-14 h-14 rounded-full bg-[#8C1D2C] hover:bg-[#6F1623] text-[#f6efe6] flex items-center justify-center shadow-[0_12px_32px_rgba(0,0,0,0.5)] border border-[#ffebd7]/20 transition-[transform,opacity,background-color] duration-300 ease-out active:scale-[0.96] motion-reduce:transition-none ${
          isOpen ? 'max-sm:opacity-0 max-sm:pointer-events-none' : 'opacity-100'
        }`}
      >
        <span className="relative w-6 h-6 inline-flex items-center justify-center">
          <MessageCircle
            className={`w-6 h-6 absolute transition-[opacity,transform] duration-300 motion-reduce:transition-none ${
              isOpen ? 'opacity-0 rotate-90 scale-75' : 'opacity-100 rotate-0 scale-100'
            }`}
          />
          <X
            className={`w-6 h-6 absolute transition-[opacity,transform] duration-300 motion-reduce:transition-none ${
              isOpen ? 'opacity-100 rotate-0 scale-100' : 'opacity-0 -rotate-90 scale-75'
            }`}
          />
        </span>
      </button>

      {/* Mobile Scrim Backdrop */}
      <div
        onClick={() => setIsOpen(false)}
        aria-hidden="true"
        className={`fixed inset-0 z-[55] bg-[#0b0705]/65 backdrop-blur-xs sm:hidden transition-opacity duration-300 motion-reduce:transition-none ${
          isOpen ? 'opacity-100 pointer-events-auto' : 'opacity-0 pointer-events-none'
        }`}
      />

      {/* Dark Glass Dialog Panel (Mobile bottom-sheet & Desktop popover) */}
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-label="Trợ lý ẩm thực Phố Cổ"
        aria-hidden={!isOpen}
        style={{
          transformOrigin: '100% 100%',
          bottom: viewportBottomOffset > 0 ? `${viewportBottomOffset}px` : undefined,
          transform:
            dragY > 0
              ? `translateY(${dragY}px)`
              : undefined,
          background: 'rgba(20, 12, 9, 0.78)',
        }}
        className={`fixed bottom-0 inset-x-0 w-full max-h-[82dvh] rounded-t-[22px] sm:bottom-24 sm:right-6 sm:left-auto sm:inset-x-auto sm:w-[396px] sm:max-h-[600px] sm:rounded-[22px] backdrop-blur-[20px] saturate-130 border border-[#ffebd7]/15 shadow-[0_32px_90px_-24px_rgba(0,0,0,0.85)] z-[60] flex flex-col text-[#f6efe6] overflow-hidden pb-[env(safe-area-inset-bottom)] transition-[opacity,transform] duration-300 ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none ${
          isOpen
            ? 'opacity-100 scale-100 translate-y-0 pointer-events-auto'
            : 'opacity-0 scale-90 translate-y-4 pointer-events-none'
        }`}
      >
        {/* Mobile Drag Handle (drag >120px to dismiss) */}
        <div
          onPointerDown={handleDragPointerDown}
          onPointerMove={handleDragPointerMove}
          onPointerUp={handleDragPointerUp}
          onPointerCancel={handleDragPointerUp}
          className="sm:hidden pt-3 pb-1.5 flex justify-center touch-none cursor-grab active:cursor-grabbing shrink-0"
        >
          <span className="w-11 h-1.5 rounded-full bg-[#ffebd7]/30" />
        </div>

        {/* Header: Lantern Avatar + Online Dot + Mobile-only X */}
        <div className="px-4 py-3 border-b border-[#ffebd7]/12 flex items-center justify-between gap-3 shrink-0 bg-[#fff0e1]/[0.04]">
          <div className="flex items-center gap-3">
            <LanternAvatar />
            <div>
              <h2 className="text-sm font-bold text-[#f6efe6]">Trợ lý ẩm thực Phố Cổ</h2>
              <div className="flex items-center gap-1.5 mt-0.5">
                <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse motion-reduce:animate-none" />
                <span className="text-[11px] text-[#f6efe6]/75">Đang trực tuyến</span>
              </div>
            </div>
          </div>

          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={handleNewSession}
              disabled={isThinking}
              aria-label="Tạo phiên chat mới"
              className="min-h-[44px] inline-flex items-center gap-1.5 px-3 py-2 rounded-[8px] border border-[#ffebd7]/20 bg-[#fff0e1]/10 text-[#f6efe6] text-xs font-semibold hover:bg-[#8C1D2C] transition-colors disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <RotateCcw className="w-4 h-4" aria-hidden="true" />
              Phiên mới
            </button>
            {/* Mobile close button (Desktop uses morphing FAB) */}
            <button
              type="button"
              onClick={() => setIsOpen(false)}
              aria-label="Đóng trợ lý"
              className="sm:hidden min-h-[44px] min-w-[44px] inline-flex items-center justify-center p-2 rounded-lg text-[#f6efe6]/75 hover:text-[#f6efe6] hover:bg-[#fff0e1]/10 transition-colors"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Message List (shrinks naturally on mobile so chips sit right below) */}
        <div className="flex-1 p-4 overflow-y-auto space-y-3">
          {messages.map((m, msgIndex) => {
            const fbState = feedbackByMsgId[m.id];
            const isFeedbackLocked =
              fbState?.status === 'submitting' || fbState?.status === 'submitted';
            // Never show thumbs up/down on initial greeting ('msg-1')
            const showFeedback =
              shouldShowFeedbackControls(m.role, isThinking) && m.id !== 'msg-1';

            return (
              <div
                key={m.id}
                className={`flex flex-col animate-in fade-in slide-in-from-bottom-2 duration-500 motion-reduce:animate-none ${
                  m.role === 'user' ? 'items-end' : 'items-start'
                }`}
              >
                <div
                  className={`max-w-[85%] px-3.5 py-2.5 text-xs sm:text-sm leading-relaxed ${
                    m.role === 'user'
                      ? 'bg-gradient-to-br from-[#a3283a] to-[#7a1726] text-[#f6efe6] rounded-[16px_4px_16px_16px]'
                      : 'bg-[#fff0e1]/[0.09] text-[#f6efe6] border border-[#ffebd7]/15 rounded-[4px_16px_16px_16px]'
                  }`}
                >
                  {m.text && renderChatMarkdown(m.text)}
                  {m.cards && m.cards.length > 0 && (
                    <div className="space-y-2 mt-2">
                      {m.cards.map((c, idx) => {
                        if (c.type === 'dish') {
                          return <DishBubbleCard key={idx} dish={c.data} />;
                        }
                        if (c.type === 'booking') {
                          return <BookingBubbleCard key={idx} booking={c.data} />;
                        }
                        if (c.type === 'voucher') {
                          return <VoucherBubbleCard key={idx} voucher={c.data} />;
                        }
                        if (c.type === 'location') {
                          return <LocationBubbleCard key={idx} location={c.data} />;
                        }
                        return null;
                      })}
                    </div>
                  )}
                </div>

                {showFeedback && (
                  <div className="mt-1 max-w-[85%] flex flex-col items-start gap-1.5">
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        disabled={isFeedbackLocked}
                        onClick={() => handleThumbsUp(m.id, msgIndex)}
                        aria-label="Hài lòng với câu trả lời"
                        aria-pressed={fbState?.rating === 5}
                        className={`min-h-[40px] min-w-[40px] inline-flex items-center justify-center rounded-lg border text-xs transition-colors ${
                          fbState?.rating === 5
                            ? 'border-[#8C1D2C] bg-[#8C1D2C]/25 text-[#f0a9a0]'
                            : 'border-transparent text-[#f6efe6]/60 hover:text-[#f6efe6] hover:bg-[#fff0e1]/10'
                        } disabled:opacity-50 disabled:cursor-not-allowed`}
                      >
                        <ThumbsUp className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        disabled={isFeedbackLocked}
                        onClick={() => handleThumbsDownClick(m.id)}
                        aria-label="Chưa hài lòng với câu trả lời"
                        aria-pressed={fbState?.rating === 1}
                        className={`min-h-[40px] min-w-[40px] inline-flex items-center justify-center rounded-lg border text-xs transition-colors ${
                          fbState?.rating === 1
                            ? 'border-[#8C1D2C] bg-[#8C1D2C]/25 text-[#f0a9a0]'
                            : 'border-transparent text-[#f6efe6]/60 hover:text-[#f6efe6] hover:bg-[#fff0e1]/10'
                        } disabled:opacity-50 disabled:cursor-not-allowed`}
                      >
                        <ThumbsDown className="w-3.5 h-3.5" />
                      </button>
                      {fbState?.status === 'submitted' && (
                        <span className="text-[11px] text-[#f6efe6]/70">
                          Đã ghi nhận phản hồi
                        </span>
                      )}
                      {fbState?.status === 'error' && (
                        <span className="text-[11px] text-amber-300">
                          Chưa thể gửi phản hồi lúc này, thử lại sau
                        </span>
                      )}
                    </div>

                    {fbState?.status === 'note_open' && (
                      <div className="w-full flex items-center gap-1.5">
                        <input
                          type="text"
                          value={fbState.note}
                          onChange={(e) => handleFeedbackNoteChange(m.id, e.target.value)}
                          onKeyDown={(e) => {
                            if (e.key === 'Enter') {
                              e.preventDefault();
                              void handleSubmitThumbsDown(m.id, msgIndex);
                            }
                          }}
                          placeholder="Góp ý thêm (không bắt buộc)..."
                          aria-label="Góp ý về câu trả lời"
                          className="flex-1 min-h-[44px] px-3 py-1.5 text-sm rounded-lg border border-[#ffebd7]/20 bg-[#fff0e1]/[0.06] text-[#f6efe6] placeholder-[#f6efe6]/45 focus:outline-none focus:border-[#8C1D2C]"
                        />
                        <button
                          type="button"
                          onClick={() => void handleSubmitThumbsDown(m.id, msgIndex)}
                          className="min-h-[44px] px-3 py-1.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#f6efe6] text-xs font-medium transition-colors shrink-0"
                        >
                          Gửi
                        </button>
                      </div>
                    )}
                  </div>
                )}
              </div>
            );
          })}

          {/* Animated 3-dot Typing Indicator */}
          {isThinking && (
            <div className="flex justify-start">
              <div
                aria-label="Trợ lý đang soạn tin"
                className="px-4 py-3 rounded-[4px_16px_16px_16px] bg-[#fff0e1]/[0.09] border border-[#ffebd7]/15 inline-flex items-center gap-1.5"
              >
                <span className="w-1.5 h-1.5 rounded-full bg-[#f6efe6]/80 animate-[typingBounce_1.2s_infinite_0ms] motion-reduce:animate-none" />
                <span className="w-1.5 h-1.5 rounded-full bg-[#f6efe6]/80 animate-[typingBounce_1.2s_infinite_200ms] motion-reduce:animate-none" />
                <span className="w-1.5 h-1.5 rounded-full bg-[#f6efe6]/80 animate-[typingBounce_1.2s_infinite_400ms] motion-reduce:animate-none" />
              </div>
            </div>
          )}

          <div ref={messagesEndRef} />
        </div>

        {/* Compact Inline Booking Quick-Form (sends via existing chat API) */}
        {showBookingQuickForm && (
          <div className="px-4 py-3 border-t border-[#ffebd7]/12 bg-[#fff0e1]/[0.05] space-y-2.5 shrink-0">
            <div className="flex items-center justify-between text-xs text-[#f6efe6]/85 font-semibold">
              <span>Chọn nhanh khung giờ &amp; số khách</span>
              <button
                type="button"
                onClick={() => setShowBookingQuickForm(false)}
                className="text-[11px] text-[#f6efe6]/60 hover:text-[#f6efe6]"
              >
                Đóng
              </button>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {QUICK_BOOKING_TIMES.map((t) => (
                <button
                  key={t}
                  type="button"
                  onClick={() => setQuickTime(t)}
                  className={`px-2.5 py-1 rounded-full text-xs border transition-colors ${
                    quickTime === t
                      ? 'bg-[#8C1D2C] border-[#8C1D2C] text-[#f6efe6]'
                      : 'border-[#ffebd7]/20 text-[#f6efe6]/80 hover:bg-[#fff0e1]/10'
                  }`}
                >
                  {t}
                </button>
              ))}
              {QUICK_BOOKING_SIZES.map((s) => (
                <button
                  key={s}
                  type="button"
                  onClick={() => setQuickSize(s)}
                  className={`px-2.5 py-1 rounded-full text-xs border transition-colors ${
                    quickSize === s
                      ? 'bg-[#8C1D2C] border-[#8C1D2C] text-[#f6efe6]'
                      : 'border-[#ffebd7]/20 text-[#f6efe6]/80 hover:bg-[#fff0e1]/10'
                  }`}
                >
                  {s}
                </button>
              ))}
            </div>
            <button
              type="button"
              disabled={isThinking}
              onClick={() => sendMessage(`Đặt bàn ${quickSize} lúc ${quickTime} tối nay`)}
              className="w-full min-h-[40px] rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#f6efe6] text-xs font-semibold transition-colors"
            >
              Gửi yêu cầu đặt bàn ({quickSize}, {quickTime})
            </button>
          </div>
        )}

        {/* Single-row Horizontal Scrollable Suggestion Chips (hidden after first user message) */}
        {!hasUserSentMessage && (
          <div className="px-4 py-2.5 border-t border-[#ffebd7]/10 flex items-center gap-2 overflow-x-auto flex-nowrap [scrollbar-width:none] [-ms-overflow-style:none] [&::-webkit-scrollbar]:hidden [mask-image:linear-gradient(to_right,black_88%,transparent)] shrink-0">
            <button
              type="button"
              onClick={() => setShowBookingQuickForm((prev) => !prev)}
              className="flex-none whitespace-nowrap min-h-[36px] px-3 py-1.5 text-xs rounded-full bg-[#8C1D2C]/80 border border-[#8C1D2C] text-[#f6efe6] hover:bg-[#8C1D2C] transition-colors"
            >
              Chọn giờ đặt bàn
            </button>
            {suggestionChips.map((chip) => (
              <button
                key={chip}
                type="button"
                disabled={isThinking}
                onClick={() => sendMessage(chip)}
                className="flex-none whitespace-nowrap min-h-[36px] px-3 py-1.5 text-xs rounded-full bg-[#fff0e1]/[0.08] border border-[#ffebd7]/20 text-[#f6efe6] hover:bg-[#fff0e1]/15 hover:border-[#ffebd7]/40 disabled:opacity-50 transition-colors active:scale-[0.98]"
              >
                {chip}
              </button>
            ))}
          </div>
        )}

        {/* Input Form (16px font-size to prevent iOS zoom, neutral border until focus) */}
        <form
          onSubmit={handleSubmit}
          className="p-3 border-t border-[#ffebd7]/12 flex items-center gap-2 shrink-0 bg-[#140c09]/60"
        >
          <input
            ref={inputRef}
            type="text"
            disabled={isThinking}
            value={inputValue}
            onChange={(e) => setInputValue(e.target.value)}
            placeholder={isThinking ? 'Đang phản hồi...' : 'Nhập câu hỏi hoặc yêu cầu...'}
            className="flex-1 min-h-[48px] px-3.5 py-2.5 text-[16px] sm:text-sm rounded-xl border border-[#ffebd7]/20 bg-[#fff0e1]/[0.06] text-[#f6efe6] placeholder-[#f6efe6]/50 focus:outline-none focus:border-[#8C1D2C] focus:shadow-[0_0_0_3px_rgba(140,29,44,0.28)] disabled:opacity-50 transition-[border-color,box-shadow]"
          />
          <button
            type="submit"
            disabled={!inputValue.trim() || isThinking}
            aria-label="Gửi tin nhắn"
            className="inline-flex items-center justify-center min-h-[48px] min-w-[48px] px-4 py-2.5 rounded-xl bg-[#8C1D2C] hover:bg-[#6F1623] disabled:opacity-40 disabled:hover:bg-[#8C1D2C] text-[#f6efe6] transition-colors active:scale-[0.98]"
          >
            <Send className="w-4 h-4" />
          </button>
        </form>
      </div>
    </>
  );
}
