import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import * as fs from 'fs';
import * as path from 'path';
import {
  createNewSessionId,
  getOrCreateSessionId,
  getAiChatService,
  liveAiChatService,
  parseSseBlock,
  LIVE_FIRST_TOKEN_TIMEOUT_MS,
  LIVE_FALLBACK_NOTICE,
} from '../../../lib/ai-chat-client';
import { mockAiChatService } from '../../../lib/ai-chat-mock';
import { ChatStreamEvent } from '../../../lib/ai-chat-contract';
import { PHO_CO_DISHES } from '../../../lib/customer-menu-data';
import {
  getAiFeedbackUrl,
  buildFeedbackMessageId,
  shouldShowFeedbackControls,
  submitAiFeedback,
} from '../AiChatWidget';

describe('AiChatWidget & AI Client Tests', () => {
  const originalEnv = process.env.NEXT_PUBLIC_AI_CHAT_MODE;

  beforeEach(() => {
    // Stub localStorage in node environment
    const store: Record<string, string> = {};
    const storageStub = {
      getItem: (k: string) => store[k] || null,
      setItem: (k: string, v: string) => {
        store[k] = v;
      },
      removeItem: (k: string) => {
        delete store[k];
      },
      clear: () => {
        for (const k of Object.keys(store)) delete store[k];
      },
    };

    const sessionStore: Record<string, string> = {};
    const sessionStorageStub = {
      getItem: (k: string) => sessionStore[k] || null,
      setItem: (k: string, v: string) => {
        sessionStore[k] = v;
      },
      removeItem: (k: string) => {
        delete sessionStore[k];
      },
      clear: () => {
        for (const k of Object.keys(sessionStore)) delete sessionStore[k];
      },
    };
    vi.stubGlobal('localStorage', storageStub);
    vi.stubGlobal('sessionStorage', sessionStorageStub);
    vi.stubGlobal('window', { localStorage: storageStub, sessionStorage: sessionStorageStub });
  });

  afterEach(() => {
    process.env.NEXT_PUBLIC_AI_CHAT_MODE = originalEnv;
    vi.unstubAllGlobals();
  });

  describe('Group A: Executable logic tests', () => {
    it('keeps session id in page memory only and rotates for a new session', () => {
      localStorage.setItem('phoco_ai_session_id', 'legacy-local-session');
      sessionStorage.setItem('phoco_ai_session_id', 'legacy-tab-session');
      const id1 = createNewSessionId();
      const v4Regex =
        /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
      expect(id1).toMatch(v4Regex);
      expect(getOrCreateSessionId()).toBe(id1);
      expect(localStorage.getItem('phoco_ai_session_id')).toBeNull();
      expect(sessionStorage.getItem('phoco_ai_session_id')).toBeNull();

      const id2 = createNewSessionId();
      expect(id2).toMatch(v4Regex);
      expect(id2).not.toBe(id1);
      expect(getOrCreateSessionId()).toBe(id2);
    });

    it('selects provider based on NEXT_PUBLIC_AI_CHAT_MODE', () => {
      delete process.env.NEXT_PUBLIC_AI_CHAT_MODE;
      expect(getAiChatService()).toBe(mockAiChatService);

      process.env.NEXT_PUBLIC_AI_CHAT_MODE = 'mock';
      expect(getAiChatService()).toBe(mockAiChatService);

      process.env.NEXT_PUBLIC_AI_CHAT_MODE = 'live';
      expect(getAiChatService()).toBe(liveAiChatService);
    });

    it('walks multi-step mock booking flow to completion', async () => {
      const testSessionId = `test-book-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      // Step 1: Initial booking request
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Đặt bàn tối nay',
        onEvent,
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      const hasDatePrompt = events.some(
        (e) => e.type === 'text' && e.text.includes('ngày nào')
      );
      expect(hasDatePrompt).toBe(true);

      // Step 2: Provide Date
      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Tối mai',
        onEvent,
        onError,
        onDone,
      });
      const hasTimePrompt = events.some(
        (e) => e.type === 'text' && e.text.includes('mấy giờ')
      );
      expect(hasTimePrompt).toBe(true);

      // Step 3: Provide Time
      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '19:00',
        onEvent,
        onError,
        onDone,
      });
      const hasPartyPrompt = events.some(
        (e) => e.type === 'text' && e.text.includes('bao nhiêu người')
      );
      expect(hasPartyPrompt).toBe(true);

      // Step 4: Provide Party Size
      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '4 người',
        onEvent,
        onError,
        onDone,
      });
      const bookingCardEvent = events.find((e) => e.type === 'booking_card');
      expect(bookingCardEvent).toBeDefined();
      if (bookingCardEvent && bookingCardEvent.type === 'booking_card') {
        expect(bookingCardEvent.booking.bookingCode).toBe('PC-MOCK-01');
        expect(bookingCardEvent.booking.tableId).toBe('TB-02');
        expect(bookingCardEvent.booking.partySize).toBe(4);
        expect(bookingCardEvent.booking.date).toBe('Tối mai');
        expect(bookingCardEvent.booking.time).toBe('19:00');
        expect(bookingCardEvent.booking.isSample).toBe(true);
        expect(bookingCardEvent.booking.note).toContain('Dữ liệu mẫu demo');
      }
    }, 20000);

    it('sums adults and children in mock booking party size step ("2 nguoi lon 2 tre em" -> 4)', async () => {
      const testSessionId = `test-party-sum-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Đặt bàn tối nay',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '21 tháng 12',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '19:00',
        onEvent,
        onError,
        onDone,
      });

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '2 nguoi lon 2 tre em',
        onEvent,
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      const textReply = events.find((e) => e.type === 'text');
      expect(textReply).toBeDefined();
      if (textReply && textReply.type === 'text') {
        expect(textReply.text).toContain('(4 người)');
      }

      const bookingCardEvent = events.find((e) => e.type === 'booking_card');
      expect(bookingCardEvent).toBeDefined();
      if (bookingCardEvent && bookingCardEvent.type === 'booking_card') {
        expect(bookingCardEvent.booking.partySize).toBe(4);
        expect(bookingCardEvent.booking.date).toBe('21/12/2026');
        expect(bookingCardEvent.booking.time).toBe('19:00');
      }
    }, 20000);

    it('normalizes Vietnamese date ("21 tháng 12" -> "21/12/2026") and time ("7 gio toi" -> "19:00") in mock flow with regression check for "2 tre em 2 nguoi lon"', async () => {
      const testSessionId = `test-norm-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Đặt bàn tối nay',
        onEvent,
        onError,
        onDone,
      });

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '21 tháng 12',
        onEvent,
        onError,
        onDone,
      });
      const dateText = events.find((e) => e.type === 'text');
      expect(dateText?.type === 'text' && dateText.text).toContain('"21/12/2026"');

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '7 gio toi',
        onEvent,
        onError,
        onDone,
      });
      const timeText = events.find((e) => e.type === 'text');
      expect(timeText?.type === 'text' && timeText.text).toContain('"19:00"');

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '2 tre em 2 nguoi lon',
        onEvent,
        onError,
        onDone,
      });

      const finalText = events.find((e) => e.type === 'text');
      expect(finalText?.type === 'text' && finalText.text).toContain('(4 người)');

      const bookingCardEvent = events.find((e) => e.type === 'booking_card');
      expect(bookingCardEvent).toBeDefined();
      if (bookingCardEvent && bookingCardEvent.type === 'booking_card') {
        expect(bookingCardEvent.booking.date).toBe('21/12/2026');
        expect(bookingCardEvent.booking.time).toBe('19:00');
        expect(bookingCardEvent.booking.partySize).toBe(4);
      }
    }, 20000);

    it('normalizes relative date ("tối nay") and period times (9h sáng, 3h chiều, 12h trưa) with fallback on unparseable text', async () => {
      const testSessionId = `test-rel-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      const now = new Date();
      const expectedToday = `${String(now.getDate()).padStart(2, '0')}/${String(
        now.getMonth() + 1
      ).padStart(2, '0')}/${now.getFullYear()}`;

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Đặt bàn tối nay',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'tối nay',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '3h chiều',
        onEvent,
        onError,
        onDone,
      });

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '2 nguoi lon 2 tre em',
        onEvent,
        onError,
        onDone,
      });

      const bookingCardEvent = events.find((e) => e.type === 'booking_card');
      expect(bookingCardEvent).toBeDefined();
      if (bookingCardEvent && bookingCardEvent.type === 'booking_card') {
        expect(bookingCardEvent.booking.date).toBe(expectedToday);
        expect(bookingCardEvent.booking.time).toBe('15:00');
        expect(bookingCardEvent.booking.partySize).toBe(4);
      }
    }, 20000);

    it('re-prompts for party size when given invalid input during booking', async () => {
      const testSessionId = `test-invalid-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Đặt bàn',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Tối mai',
        onEvent,
        onError,
        onDone,
      });
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: '19:00',
        onEvent,
        onError,
        onDone,
      });

      events.length = 0;
      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'chưa biết nữa',
        onEvent,
        onError,
        onDone,
      });

      const hasCard = events.some((e) => e.type === 'booking_card');
      expect(hasCard).toBe(false);
      const hasReprompt = events.some(
        (e) => e.type === 'text' && e.text.includes('số lượng người cụ thể')
      );
      expect(hasReprompt).toBe(true);
    }, 20000);

    it('returns 2-3 real dish cards from PHO_CO_DISHES on dish recommendation intent', async () => {
      const testSessionId = `test-dish-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Gợi ý món cho 2 người',
        onEvent,
        onError,
        onDone,
      });

      const dishCards = events.filter((e) => e.type === 'dish_card');
      expect(dishCards.length).toBeGreaterThanOrEqual(2);
      expect(dishCards.length).toBeLessThanOrEqual(3);

      const realIds = PHO_CO_DISHES.map((d) => d.id);
      for (const card of dishCards) {
        if (card.type === 'dish_card') {
          expect(realIds).toContain(card.dish.id);
          expect(Number.isInteger(card.dish.price)).toBe(true);
          const sourceDish = PHO_CO_DISHES.find((d) => d.id === card.dish.id);
          expect(card.dish.price).toBe(sourceDish?.price);
        }
      }
    }, 15000);

    it('returns vegetarian dishes including Nấm Đông Cô Kho Tộ Chay on vegetarian intent', async () => {
      const testSessionId = `test-veg-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Món chay có gì?',
        onEvent,
        onError,
        onDone,
      });

      const dishCards = events.filter((e) => e.type === 'dish_card');
      expect(dishCards.length).toBeGreaterThanOrEqual(1);
      const hasMushroom = dishCards.some(
        (c) => c.type === 'dish_card' && c.dish.id === 'dish-nam-kho-to-chay'
      );
      expect(hasMushroom).toBe(true);
    }, 15000);

    it('returns sample voucher card on voucher intent with 10% discount', async () => {
      const testSessionId = `test-voucher-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Voucher hôm nay',
        onEvent,
        onError,
        onDone,
      });

      const voucherEvents = events.filter((e) => e.type === 'voucher_card');
      expect(voucherEvents.length).toBe(1);
      if (voucherEvents[0] && voucherEvents[0].type === 'voucher_card') {
        expect(voucherEvents[0].voucher.code).toBe('VOUCHER_PHOCO10');
        expect(voucherEvents[0].voucher.discountText).toContain('10%');
        expect(voucherEvents[0].voucher.isSample).toBe(true);
        expect(voucherEvents[0].voucher.validUntil).toBe('31/12/2026');
      }
    }, 15000);

    it('returns polite fallback response without cards on off-script message', async () => {
      const testSessionId = `test-fallback-${Date.now()}`;
      const events: ChatStreamEvent[] = [];
      const onEvent = (e: ChatStreamEvent) => events.push(e);
      const onError = vi.fn();
      const onDone = vi.fn();

      await mockAiChatService.sendMessage({
        sessionId: testSessionId,
        message: 'Thời tiết hôm nay thế nào bạn ơi?',
        onEvent,
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);

      const textEvents = events.filter((e) => e.type === 'text');
      expect(textEvents.length).toBeGreaterThanOrEqual(1);

      const lastEvent = events[events.length - 1];
      expect(lastEvent.type).toBe('done');

      const cardEvents = events.filter(
        (e) =>
          e.type === 'dish_card' ||
          e.type === 'booking_card' ||
          e.type === 'voucher_card'
      );
      expect(cardEvents.length).toBe(0);
    }, 15000);

    it('parses live SSE blocks for dish, booking, voucher, and done correctly', () => {
      // Dish card SSE block
      const dishBlock =
        'event: dish_card\ndata: {"dish_id":"DISH-001","name":"Chả Cá Lã Vọng","price":180000,"available":true}';
      const dishEvent = parseSseBlock(dishBlock);
      expect(dishEvent).toEqual({
        type: 'dish_card',
        dish: {
          id: 'DISH-001',
          name: 'Chả Cá Lã Vọng',
          price: 180000,
          description: 'Đang phục vụ sẵn sàng',
          imageUrl: expect.any(String),
          badge: undefined,
        },
      });

      // Booking card SSE block
      const bookingBlock =
        'event: booking_card\ndata: {"booking_code":"PC-123456","name":"Nguyen Van A","phone_masked":"090***123","date":"2026-11-25","time":"19:00","party_size":4,"table_id":"TB-02","status":"CONFIRMED"}';
      const bookingEvent = parseSseBlock(bookingBlock);
      expect(bookingEvent).toEqual({
        type: 'booking_card',
        booking: {
          bookingCode: 'PC-123456',
          tableId: 'TB-02',
          guestName: 'Nguyen Van A',
          phone: '090***123',
          date: '2026-11-25',
          time: '19:00',
          partySize: 4,
          status: 'CONFIRMED',
          note: undefined,
          isSample: false,
        },
      });

      // Voucher card SSE block
      const voucherBlock =
        'event: voucher_card\ndata: {"code":"PHOCO10","discount_vnd":50000,"min_order_vnd":200000,"expiry":"2026-12-31"}';
      const voucherEvent = parseSseBlock(voucherBlock);
      expect(voucherEvent).toEqual({
        type: 'voucher_card',
        voucher: {
          code: 'PHOCO10',
          title: 'PHOCO10',
          discountText: expect.stringContaining('50.000'),
          conditions: expect.stringContaining('200.000'),
          validUntil: '2026-12-31',
          isSample: false,
        },
      });

      // Done block
      const doneBlock = 'event: done\ndata: {"status":"completed"}';
      expect(parseSseBlock(doneBlock)).toEqual({ type: 'done' });

      // Plain data: [DONE]
      expect(parseSseBlock('data: [DONE]')).toEqual({ type: 'done' });

      // Error block
      const errorBlock = 'event: error\ndata: Lỗi hệ thống';
      expect(parseSseBlock(errorBlock)).toEqual({
        type: 'error',
        message: 'Lỗi hệ thống',
      });
    });

    it('preserves leading and trailing spaces in SSE text tokens and concatenates chunks directly', () => {
      // SSE spec: strip at most 1 space after "data:", preserve remaining spaces
      expect(parseSseBlock('event: text\ndata:  hello')).toEqual({
        type: 'text',
        text: ' hello',
      });
      expect(parseSseBlock('event: text\ndata: world ')).toEqual({
        type: 'text',
        text: 'world ',
      });
      expect(parseSseBlock('event: text\ndata:no-space')).toEqual({
        type: 'text',
        text: 'no-space',
      });

      // Concatenating streamed text chunks directly without inserting newline
      const chunks = [
        parseSseBlock('event: text\ndata: Phở '),
        parseSseBlock('event: text\ndata: bò '),
        parseSseBlock('event: text\ndata: tái'),
      ];
      let combined = '';
      for (const evt of chunks) {
        if (evt && evt.type === 'text') {
          combined += evt.text;
        }
      }
      expect(combined).toBe('Phở bò tái');
    });
  });

  describe('Group B: Source-inspection assertions on AiChatWidget.tsx', () => {
    const widgetPath = path.resolve(
      __dirname,
      '../../../../src/components/guest/AiChatWidget.tsx'
    );
    const widgetSource = fs.readFileSync(widgetPath, 'utf8');

    it('asserts open/close wiring, Escape key, and backdrop click in source', () => {
      expect(widgetSource).toContain("'Mở trợ lý ẩm thực Phố Cổ'");
      expect(widgetSource).toContain("'Đóng trợ lý'");
      // FAB opening invocation
      expect(widgetSource).toContain('onClick={() => setIsOpen((prev) => !prev)}');
      // Backdrop element click closing
      expect(widgetSource).toContain('onClick={() => setIsOpen(false)}');
      // Escape key handler
      expect(widgetSource).toContain("e.key === 'Escape'");
      expect(widgetSource).toContain('setIsOpen(false)');
    });

    it('asserts all 4 suggestion chips in exact order in source', () => {
      const idx1 = widgetSource.indexOf('Đặt bàn tối nay');
      const idx2 = widgetSource.indexOf('Gợi ý món cho 2 người');
      const idx3 = widgetSource.indexOf('Món chay có gì?');
      const idx4 = widgetSource.indexOf('Voucher hôm nay');

      expect(idx1).toBeGreaterThan(-1);
      expect(idx2).toBeGreaterThan(idx1);
      expect(idx3).toBeGreaterThan(idx2);
      expect(idx4).toBeGreaterThan(idx3);
    });

    it('asserts phoco:open-booking event listener and opening path in source', () => {
      expect(widgetSource).toContain("addEventListener('phoco:open-booking'");
      expect(widgetSource).toContain("removeEventListener('phoco:open-booking'");
      // Handler path opening widget and sending booking chip
      expect(widgetSource).toContain('setIsOpen(true)');
      expect(widgetSource).toContain("sendMessage('Đặt bàn tối nay')");
      expect(widgetSource).toContain('isOpenRef.current');
    });

    it('asserts accessibility dialog role and modal attributes in source', () => {
      expect(widgetSource).toContain('role="dialog"');
      expect(widgetSource).toContain('aria-modal="true"');
      expect(widgetSource).toContain('aria-label="Trợ lý ẩm thực Phố Cổ"');
    });

    it('asserts SSE text chunks concatenate directly without newline in source', () => {
      expect(widgetSource).toContain('textAccumulator += event.text;');
      expect(widgetSource).not.toContain('`${textAccumulator}\\n${event.text}`');
    });
  });

  describe('Group C: Live SSE client timeout & mock fallback tests', () => {
    afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
    });

    it('streams live text + dish_card + done without falling back to mock', async () => {
      const encoder = new TextEncoder();
      const ssePayload =
        'event: text\r\ndata: Phở Bò Đặc Biệt có giá 75.000 VND.\r\n\r\n' +
        'event: dish_card\r\ndata: {"dish_id":"D-01","name":"Phở Bò Đặc Biệt","price":75000,"available":true}\r\n\r\n' +
        'event: done\r\ndata: {"status":"completed"}\r\n\r\n';

      const stream = new ReadableStream<Uint8Array>({
        start(controller) {
          controller.enqueue(encoder.encode(ssePayload));
          controller.close();
        },
      });

      vi.stubGlobal(
        'fetch',
        vi.fn().mockResolvedValue({
          ok: true,
          status: 200,
          body: stream,
        })
      );

      const events: ChatStreamEvent[] = [];
      const onError = vi.fn();
      const onDone = vi.fn();

      await liveAiChatService.sendMessage({
        sessionId: '11111111-1111-4111-8111-111111111111',
        message: 'Phở bò giá bao nhiêu?',
        onEvent: (e) => events.push(e),
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      expect(events).toEqual([
        { type: 'text', text: 'Phở Bò Đặc Biệt có giá 75.000 VND.' },
        {
          type: 'dish_card',
          dish: expect.objectContaining({
            id: 'D-01',
            name: 'Phở Bò Đặc Biệt',
            price: 75000,
          }),
        },
        { type: 'done' },
      ]);
      expect(
        events.some((e) => e.type === 'text' && e.text.includes('bản demo'))
      ).toBe(false);
    });

    it('apologizes with hotline and no mock reply when live fetch rejects immediately', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn().mockRejectedValue(new TypeError('Failed to fetch'))
      );

      const events: ChatStreamEvent[] = [];
      const onError = vi.fn();
      const onDone = vi.fn();

      await liveAiChatService.sendMessage({
        sessionId: `fallback-reject-${Date.now()}`,
        message: 'Voucher hôm nay',
        onEvent: (e) => events.push(e),
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      expect(events).toEqual([
        { type: 'text', text: LIVE_FALLBACK_NOTICE },
        { type: 'done' },
      ]);
      expect(LIVE_FALLBACK_NOTICE).toContain('0979880454');
      expect(LIVE_FALLBACK_NOTICE).not.toContain('bản demo');
    });

    it('apologizes with hotline and no mock reply when live returns HTTP 503', async () => {
      vi.stubGlobal(
        'fetch',
        vi.fn().mockResolvedValue({
          ok: false,
          status: 503,
        })
      );

      const events: ChatStreamEvent[] = [];
      const onError = vi.fn();
      const onDone = vi.fn();

      await liveAiChatService.sendMessage({
        sessionId: `fallback-503-${Date.now()}`,
        message: 'Voucher hôm nay',
        onEvent: (e) => events.push(e),
        onError,
        onDone,
      });

      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      expect(events).toEqual([
        { type: 'text', text: LIVE_FALLBACK_NOTICE },
        { type: 'done' },
      ]);
    });

    it('aborts hanging live fetch after 30s timeout and apologizes without mock', async () => {
      vi.useFakeTimers();

      const mockSpy = vi
        .spyOn(mockAiChatService, 'sendMessage')
        .mockImplementation(async ({ onEvent, onDone }) => {
          onEvent({ type: 'text', text: 'Mock reply after timeout' });
          onEvent({ type: 'done' });
          onDone();
        });

      vi.stubGlobal(
        'fetch',
        vi.fn().mockImplementation(
          (_url: string, init?: RequestInit) =>
            new Promise((_resolve, reject) => {
              init?.signal?.addEventListener('abort', () => {
                reject(new DOMException('Aborted', 'AbortError'));
              });
            })
        )
      );

      const events: ChatStreamEvent[] = [];
      const onError = vi.fn();
      const onDone = vi.fn();

      const promise = liveAiChatService.sendMessage({
        sessionId: '22222222-2222-4222-8222-222222222222',
        message: 'Gợi ý món chay',
        onEvent: (e) => events.push(e),
        onError,
        onDone,
      });

      await vi.advanceTimersByTimeAsync(LIVE_FIRST_TOKEN_TIMEOUT_MS);
      await promise;

      expect(LIVE_FIRST_TOKEN_TIMEOUT_MS).toBe(30_000);
      expect(onError).not.toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      expect(mockSpy).not.toHaveBeenCalled();
      expect(events[0]).toEqual({ type: 'text', text: LIVE_FALLBACK_NOTICE });
      expect(events[1]).toEqual({ type: 'done' });
    });

    it('does NOT fallback to mock if error happens after at least 1 event was streamed', async () => {
      const encoder = new TextEncoder();
      const mockSpy = vi.spyOn(mockAiChatService, 'sendMessage');

      let readCount = 0;
      const reader = {
        async read() {
          readCount += 1;
          if (readCount === 1) {
            return {
              done: false,
              value: encoder.encode('event: text\ndata: Đang kiểm tra...\n\n'),
            };
          }
          throw new Error('Mid-stream network disconnect');
        },
      };

      vi.stubGlobal(
        'fetch',
        vi.fn().mockResolvedValue({
          ok: true,
          status: 200,
          body: { getReader: () => reader },
        })
      );

      const events: ChatStreamEvent[] = [];
      const onError = vi.fn();
      const onDone = vi.fn();

      await liveAiChatService.sendMessage({
        sessionId: '33333333-3333-4333-8333-333333333333',
        message: 'Kiểm tra bàn trống',
        onEvent: (e) => events.push(e),
        onError,
        onDone,
      });

      expect(events).toEqual([{ type: 'text', text: 'Đang kiểm tra...' }]);
      expect(mockSpy).not.toHaveBeenCalled();
      expect(onError).toHaveBeenCalledTimes(1);
      expect(onDone).not.toHaveBeenCalled();
    });
  });

  describe('Group D: Guest AI feedback buttons & submission tests', () => {
    const widgetPath = path.resolve(
      __dirname,
      '../../../../src/components/guest/AiChatWidget.tsx'
    );
    const widgetSource = fs.readFileSync(widgetPath, 'utf8');
    const originalChatUrl = process.env.NEXT_PUBLIC_AI_CHAT_URL;

    afterEach(() => {
      if (originalChatUrl === undefined) {
        delete process.env.NEXT_PUBLIC_AI_CHAT_URL;
      } else {
        process.env.NEXT_PUBLIC_AI_CHAT_URL = originalChatUrl;
      }
      vi.restoreAllMocks();
    });

    it('submits thumbs-up feedback (rating 5) to the derived feedback URL with only allowed fields', async () => {
      process.env.NEXT_PUBLIC_AI_CHAT_URL = 'http://localhost:8000/api/v1/chat/';
      const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
      vi.stubGlobal('fetch', fetchMock);

      const sessionId = '44444444-4444-4444-8444-444444444444';
      const ok = await submitAiFeedback({
        sessionId,
        messageIndex: 2,
        rating: 5,
        note: null,
      });

      expect(ok).toBe(true);
      expect(getAiFeedbackUrl()).toBe('http://localhost:8000/api/v1/chat/feedback');
      expect(fetchMock).toHaveBeenCalledTimes(1);

      const [calledUrl, init] = fetchMock.mock.calls[0] as [string, RequestInit];
      expect(calledUrl).toBe('http://localhost:8000/api/v1/chat/feedback');
      expect(init.method).toBe('POST');
      expect(init.headers).toEqual({ 'Content-Type': 'application/json' });

      const parsedBody = JSON.parse(String(init.body));
      const uuidRegex =
        /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
      const expectedMessageId = buildFeedbackMessageId(sessionId, 2);
      expect(expectedMessageId).toMatch(uuidRegex);
      expect(expectedMessageId).toBe(buildFeedbackMessageId(sessionId, 2));
      expect(expectedMessageId).not.toBe(buildFeedbackMessageId(sessionId, 4));
      expect(parsedBody).toEqual({
        session_id: sessionId,
        message_id: expectedMessageId,
        rating: 5,
        note: null,
      });
      // Ensure no PII or chat content keys are ever included
      expect(Object.keys(parsedBody).sort()).toEqual([
        'message_id',
        'note',
        'rating',
        'session_id',
      ]);
    });

    it('submits thumbs-down feedback (rating 1) with trimmed note and wires note box in widget', async () => {
      delete process.env.NEXT_PUBLIC_AI_CHAT_URL;
      const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
      vi.stubGlobal('fetch', fetchMock);

      const sessionId = '55555555-5555-4555-8555-555555555555';
      const ok = await submitAiFeedback({
        sessionId,
        messageIndex: 4,
        rating: 1,
        note: '  Gợi ý chưa đúng món chay  ',
      });

      expect(ok).toBe(true);
      const [calledUrl, init] = fetchMock.mock.calls[0] as [string, RequestInit];
      expect(calledUrl).toBe('http://localhost:8000/api/v1/chat/feedback');
      expect(JSON.parse(String(init.body))).toEqual({
        session_id: sessionId,
        message_id: buildFeedbackMessageId(sessionId, 4),
        rating: 1,
        note: 'Gợi ý chưa đúng món chay',
      });

      // Verify thumbs-down opens note box and buttons meet >= 44px touch target
      expect(widgetSource).toContain("status: 'note_open'");
      expect(widgetSource).toContain('aria-label="Góp ý về câu trả lời"');
      expect(widgetSource).toContain('min-h-[44px] min-w-[44px]');
    });

    it('handles feedback fetch rejection gracefully without crashing and still locks buttons as submitted', async () => {
      const consoleSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
      vi.stubGlobal(
        'fetch',
        vi.fn().mockRejectedValue(new TypeError('Network unreachable'))
      );

      const ok = await submitAiFeedback({
        sessionId: '66666666-6666-4666-8666-666666666666',
        messageIndex: 2,
        rating: 5,
        note: null,
      });

      expect(ok).toBe(false);
      expect(consoleSpy).toHaveBeenCalledTimes(1);

      // Verify widget transitions to error on network failure (allowing retry) and submitted on success
      expect(widgetSource).toContain("status: ok ? 'submitted' : 'error'");
      expect(widgetSource).toContain('disabled={isFeedbackLocked}');
      expect(widgetSource).toContain('Chưa thể gửi phản hồi lúc này, thử lại sau');
      expect(widgetSource).toContain('Đã ghi nhận phản hồi');
    });

    it('hides feedback controls on user bubbles and while isThinking is true', () => {
      expect(shouldShowFeedbackControls('assistant', false)).toBe(true);
      expect(shouldShowFeedbackControls('assistant', true)).toBe(false);
      expect(shouldShowFeedbackControls('user', false)).toBe(false);
      expect(shouldShowFeedbackControls('user', true)).toBe(false);

      expect(widgetSource).toContain(
        "shouldShowFeedbackControls(m.role, isThinking) && m.id !== 'msg-1'"
      );
      expect(widgetSource).toContain('{showFeedback && (');
    });

    it('uses dark glass panel, single-row chips, morphing FAB, and online status', () => {
      expect(widgetSource).toContain('rgba(20, 12, 9, 0.78)');
      expect(widgetSource).toContain('Đang trực tuyến');
      expect(widgetSource).toContain('overflow-x-auto flex-nowrap');
      expect(widgetSource).toContain('dragY > 120');
      expect(widgetSource).toContain('text-[16px]');
    });
  });
});
