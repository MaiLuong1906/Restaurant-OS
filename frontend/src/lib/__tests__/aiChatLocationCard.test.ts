import { describe, expect, it } from "vitest";
import { parseSseBlock, textMentionsRestaurantAddress } from "../ai-chat-client";

describe("location card fallback", () => {
  it("nhan dien dia chi ke ca NBSP giua cac tu", () => {
    expect(textMentionsRestaurantAddress("Quán nằm tại số 12 Hàng Bè, Hoàn Kiếm")).toBe(true);
    expect(textMentionsRestaurantAddress("12 Hang Be, Ha Noi")).toBe(true);
    expect(textMentionsRestaurantAddress("Bạn thử phở bò nhé")).toBe(false);
  });

  it("parse duoc su kien location_card tu SSE", () => {
    const block = [
      "event: location_card",
      "data: {\"name\":\"Phố Cổ\",\"address\":\"12 Hàng Bè, Hoàn Kiếm, Hà Nội\",\"maps_url\":\"https://www.google.com/maps/search/?api=1&query=12\"}",
    ].join("\n");
    const ev = parseSseBlock(block);
    expect(ev?.type).toBe("location_card");
    if (ev?.type === "location_card") {
      expect(ev.location.address).toContain("12 Hàng Bè");
      expect(ev.location.mapsUrl).toContain("google.com/maps");
    }
  });
});
