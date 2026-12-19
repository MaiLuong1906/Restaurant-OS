import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';

const WS_URL = process.env.NEXT_PUBLIC_WS_URL || 'http://localhost:8080/ws';

let stompClientInstance: Client | null = null;

export function getStompClient(): Client {
  if (stompClientInstance) {
    return stompClientInstance;
  }

  stompClientInstance = new Client({
    webSocketFactory: () => new SockJS(WS_URL),
    reconnectDelay: 5000,
    heartbeatIncoming: 25000,
    heartbeatOutgoing: 25000,
    debug: (str) => {
      if (process.env.NODE_ENV !== 'production') {
        console.log('[STOMP]:', str);
      }
    },
  });

  return stompClientInstance;
}

/**
 * Tạo STOMP Client chuyên biệt cho phiên Khách hàng tại bàn,
 * tự động đính kèm header X-Table-Token trong STOMP CONNECT frame (khớp StompAuthChannelInterceptor).
 */
export function createTableStompClient(tableToken: string): Client {
  return new Client({
    webSocketFactory: () => new SockJS(WS_URL),
    connectHeaders: {
      'X-Table-Token': tableToken,
    },
    reconnectDelay: 4000,
    heartbeatIncoming: 20000,
    heartbeatOutgoing: 20000,
    debug: (str) => {
      if (process.env.NODE_ENV !== 'production') {
        console.log('[TABLE-STOMP]:', str);
      }
    },
  });
}

/**
 * Tạo STOMP Client cho nhân viên (Waiter / POS) mang JWT Bearer token.
 */
export function createStaffStompClient(accessToken: string): Client {
  return new Client({
    webSocketFactory: () => new SockJS(WS_URL),
    connectHeaders: {
      Authorization: `Bearer ${accessToken}`,
    },
    reconnectDelay: 4000,
    heartbeatIncoming: 20000,
    heartbeatOutgoing: 20000,
    debug: (str) => {
      if (process.env.NODE_ENV !== 'production') {
        console.log('[STAFF-STOMP]:', str);
      }
    },
  });
}
