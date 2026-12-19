export interface QrTableAccessResult {
  allowed: boolean;
  normalizedStatus: string;
  errorMessage: string | null;
}

/**
 * Đánh giá quyền mở phiên QR tại bàn theo trạng thái bàn từ Backend.
 * Nguyên tắc Fail-closed (chặt chẽ): chỉ cho phép vào luồng gọi món khi bàn đang `SERVING`.
 * Các trạng thái VACANT, CLEANING, RESERVED, BILLING hoặc trạng thái lạ đều bị chặn và phải xóa token bàn.
 */
export function evaluateQrTableAccess(rawStatus?: string | null): QrTableAccessResult {
  const normalizedStatus = (rawStatus ?? '').trim().toUpperCase() || 'VACANT';

  if (normalizedStatus === 'SERVING') {
    return {
      allowed: true,
      normalizedStatus,
      errorMessage: null,
    };
  }

  switch (normalizedStatus) {
    case 'VACANT':
      return {
        allowed: false,
        normalizedStatus,
        errorMessage:
          'Bàn chưa được mở. Quý khách vui lòng liên hệ nhân viên phục vụ để mở bàn.',
      };
    case 'CLEANING':
      return {
        allowed: false,
        normalizedStatus,
        errorMessage:
          'Bàn này đang được nhân viên dọn dẹp và chuẩn bị. Quý khách vui lòng đợi giây lát hoặc liên hệ nhân viên phục vụ.',
      };
    case 'RESERVED':
      return {
        allowed: false,
        normalizedStatus,
        errorMessage:
          'Bàn này đã được khách hàng khác đặt trước. Quý khách vui lòng liên hệ nhân viên phục vụ để nhận bàn hoặc sắp xếp bàn mới.',
      };
    case 'BILLING':
      return {
        allowed: false,
        normalizedStatus,
        errorMessage:
          'Bàn này đang trong quá trình thanh toán. Quý khách vui lòng liên hệ nhân viên phục vụ.',
      };
    default:
      return {
        allowed: false,
        normalizedStatus,
        errorMessage:
          'Bàn hiện không khả dụng để gọi món. Quý khách vui lòng liên hệ nhân viên phục vụ.',
      };
  }
}
