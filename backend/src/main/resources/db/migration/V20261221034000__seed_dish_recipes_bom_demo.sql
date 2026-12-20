-- Bổ sung nguyên liệu + công thức định lượng (BOM) cho món demo 21/12/2026
-- Idempotent: chạy lại không nhân đôi (ON CONFLICT theo code / cặp dish+ingredient).

-- 1) Nguyên liệu bổ sung (tồn kho chỉnh để số phần tính ngược khớp hiển thị demo)
INSERT INTO inventory_items (id, code, name, unit, current_stock, minimum_threshold, cost_per_unit,
                             base_unit, purchase_unit, purchase_to_base_ratio, item_type, shelf_life_hours,
                             preferred_supplier_id, created_at, updated_at)
VALUES
  (md5('inv-NL-BOT-GAO')::uuid,    'NL-BOT-GAO',    'Bột gạo',        'kg',  3.000, 0.500,  22000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-TOM-TUOI')::uuid,   'NL-TOM-TUOI',   'Tôm tươi',       'kg',  3.000, 0.500, 280000, 'gram', 'kg', 1000, 'RAW',  24, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-COM-TUOI')::uuid,   'NL-COM-TUOI',   'Cốm tươi',       'kg',  2.400, 0.400, 160000, 'gram', 'kg', 1000, 'RAW',  48, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-GA-TA')::uuid,      'NL-GA-TA',      'Gà ta',          'kg',  4.500, 0.750, 150000, 'gram', 'kg', 1000, 'RAW',  48, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-TRUNG-GA')::uuid,   'NL-TRUNG-GA',   'Trứng gà',       'quả', 60.000, 10.000,  3500, 'piece', 'quả',   1, 'RAW', 336, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-BANH-DA-NEM')::uuid,'NL-BANH-DA-NEM','Bánh đa nem',    'lá',  90.000, 15.000,   800, 'piece', 'lá',    1, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-CA-LANG')::uuid,    'NL-CA-LANG',    'Cá lăng',        'kg',  3.600, 0.600, 320000, 'gram', 'kg', 1000, 'RAW',  24, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-LUON')::uuid,       'NL-LUON',       'Lươn',           'kg',  3.000, 0.500, 260000, 'gram', 'kg', 1000, 'RAW',  24, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-CUA-BE')::uuid,     'NL-CUA-BE',     'Cua bể',         'kg',  1.500, 0.250, 450000, 'gram', 'kg', 1000, 'RAW',  24, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-CA-TRAM')::uuid,    'NL-CA-TRAM',    'Cá trắm',        'kg',  4.500, 0.750, 120000, 'gram', 'kg', 1000, 'RAW',  24, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-DAU-XANH')::uuid,   'NL-DAU-XANH',   'Đậu xanh',       'kg',  1.200, 0.200,  55000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-GAO-NEP')::uuid,    'NL-GAO-NEP',    'Gạo nếp',        'kg',  3.000, 0.500,  32000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-HAT-SEN')::uuid,    'NL-HAT-SEN',    'Hạt sen',        'kg',  0.900, 0.150, 280000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-DUONG')::uuid,      'NL-DUONG',      'Đường',          'kg',  2.000, 0.300,  24000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-DAU-NANH')::uuid,   'NL-DAU-NANH',   'Đậu nành',       'kg',  1.500, 0.250,  40000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-CHANH')::uuid,      'NL-CHANH',      'Chanh tươi',     'kg',  1.500, 0.250,  35000, 'gram', 'kg', 1000, 'RAW', 168, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-MO-NGAM')::uuid,    'NL-MO-NGAM',    'Mơ ngâm',        'kg',  1.500, 0.250,  70000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-SAU-NGAM')::uuid,   'NL-SAU-NGAM',   'Sấu ngâm',       'kg',  1.500, 0.250,  70000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-RUOU-MO')::uuid,    'NL-RUOU-MO',    'Rượu mơ',        'lít', 3.000, 0.500, 120000, 'ml',   'lít', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-RUOU-NEP')::uuid,   'NL-RUOU-NEP',   'Rượu nếp',       'lít', 3.000, 0.500,  90000, 'ml',   'lít', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-MANG-KHO')::uuid,   'NL-MANG-KHO',   'Măng khô',       'kg',  0.900, 0.150, 180000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-MIEN-DONG')::uuid,  'NL-MIEN-DONG',  'Miến dong',      'kg',  1.500, 0.250,  65000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-CA-PHAO')::uuid,    'NL-CA-PHAO',    'Cà pháo',        'kg',  1.500, 0.250,  30000, 'gram', 'kg', 1000, 'RAW', 168, '11111111-1111-1111-1111-111111111002', now(), now()),
  (md5('inv-NL-BO-KHO')::uuid,     'NL-BO-KHO',     'Bò khô',         'kg',  1.500, 0.250, 550000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-BONG-BI')::uuid,    'NL-BONG-BI',    'Bóng bì',        'kg',  0.600, 0.100, 350000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-RUOU-VANG')::uuid,  'NL-RUOU-VANG',  'Rượu vang đỏ',   'lít', 0.900, 0.150, 180000, 'ml',   'lít', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now()),
  (md5('inv-NL-LONG-NHAN')::uuid,  'NL-LONG-NHAN',  'Long nhãn',      'kg',  0.600, 0.100, 320000, 'gram', 'kg', 1000, 'RAW', 720, '11111111-1111-1111-1111-111111111001', now(), now())
ON CONFLICT (name) DO NOTHING;


-- 2) Công thức định lượng theo suất bán (quantity_required = lượng nguyên liệu / 1 phần)
INSERT INTO dish_recipes (id, dish_id, inventory_item_id, quantity_required, gross_quantity, net_quantity, waste_percentage, portion_id, created_at, updated_at)
SELECT md5('recipe-' || d.name || '-' || i.code)::uuid, d.id, i.id, x.qty, x.qty, x.qty, 0, NULL, now(), now()
FROM (VALUES
  -- Bánh Cuốn Thanh Trì: bột gạo 100g + heo xay 40g + rau 20g -> 30 phần
  ('Bánh Cuốn Thanh Trì','NL-BOT-GAO',0.100),('Bánh Cuốn Thanh Trì','NL-HEO-XAY',0.040),('Bánh Cuốn Thanh Trì','NL-RAU-SONG',0.020),
  -- Bánh Tôm Hồ Tây: tôm 100g + bột 50g + rau 30g -> 30 phần
  ('Bánh Tôm Hồ Tây','NL-TOM-TUOI',0.100),('Bánh Tôm Hồ Tây','NL-BOT-GAO',0.050),('Bánh Tôm Hồ Tây','NL-RAU-SONG',0.030),
  -- Chả Cốm Làng Vòng: cốm 80g + heo xay 60g -> 30 phần
  ('Chả Cốm Làng Vòng','NL-COM-TUOI',0.080),('Chả Cốm Làng Vòng','NL-HEO-XAY',0.060),
  -- Bánh Cốm Hàng Than: cốm 60g + đậu xanh 40g -> 30 phần
  ('Bánh Cốm Hàng Than','NL-COM-TUOI',0.060),('Bánh Cốm Hàng Than','NL-DAU-XANH',0.040),
  -- Phở Gà Ta: gà 150g + bánh phở 200g + nước dùng 350ml + rau 20g -> 30 phần
  ('Phở Gà Ta','NL-GA-TA',0.150),('Phở Gà Ta','NL-BANH-PHO',0.200),('Phở Gà Ta','PREP-PHO',0.350),('Phở Gà Ta','NL-RAU-SONG',0.020),
  -- Phở sốt vang: vang 50ml + bò nạm 150g + bánh phở 200g + nước dùng 350ml -> 18 phần
  ('Phở sốt vang','NL-RUOU-VANG',0.050),('Phở sốt vang','NL-BO-NAM',0.150),('Phở sốt vang','NL-BANH-PHO',0.200),('Phở sốt vang','PREP-PHO',0.350),
  -- Phở Bò Đặc Biệt bổ sung nước dùng + thịt bò đã thái (giữ 32 phần theo xương bò)
  ('Phở Bò Đặc Biệt','PREP-PHO',0.350),('Phở Bò Đặc Biệt','PREP-BO',0.100),
  -- Bún Thang: bún 150g + nước dùng 300ml + gà 50g + trứng 2 quả + rau 20g -> 30 phần
  ('Bún Thang','NL-BUN',0.150),('Bún Thang','PREP-PHO',0.300),('Bún Thang','NL-GA-TA',0.050),('Bún Thang','NL-TRUNG-GA',2.000),('Bún Thang','NL-RAU-SONG',0.020),
  -- Nem Rán Hà Nội: bánh đa 3 lá + heo xay 100g + rau 30g -> 30 phần
  ('Nem Rán Hà Nội','NL-BANH-DA-NEM',3.000),('Nem Rán Hà Nội','NL-HEO-XAY',0.100),('Nem Rán Hà Nội','NL-RAU-SONG',0.030),
  -- Nem Cua Bể: cua 50g + bánh đa 3 lá + heo xay 50g -> 30 phần
  ('Nem Cua Bể','NL-CUA-BE',0.050),('Nem Cua Bể','NL-BANH-DA-NEM',3.000),('Nem Cua Bể','NL-HEO-XAY',0.050),
  -- Nem Lụi bổ sung rau sống (giữ 59 phần theo heo xay)
  ('Nem Lụi Nướng Sả','NL-RAU-SONG',0.030),
  -- Chả Cá Lã Vọng: cá lăng 120g + bún 100g + rau 50g + sả 10g -> 30 phần
  ('Chả Cá Lã Vọng','NL-CA-LANG',0.120),('Chả Cá Lã Vọng','NL-BUN',0.100),('Chả Cá Lã Vọng','NL-RAU-SONG',0.050),('Chả Cá Lã Vọng','NL-SA',0.010),
  -- Miến Lươn Nước / Trộn: lươn 100g + miến 50g -> 30 phần mỗi món
  ('Miến Lươn Nước','NL-LUON',0.100),('Miến Lươn Nước','NL-MIEN-DONG',0.050),('Miến Lươn Nước','NL-RAU-SONG',0.020),
  ('Miến Lươn Trộn','NL-LUON',0.100),('Miến Lươn Trộn','NL-MIEN-DONG',0.050),('Miến Lươn Trộn','NL-TRUNG-GA',1.000),('Miến Lươn Trộn','NL-RAU-SONG',0.030),
  -- Gà Ta Luộc Lá Chanh: gà 150g + rau 30g + muối 5g -> 30 phần
  ('Gà Ta Luộc Lá Chanh','NL-GA-TA',0.150),('Gà Ta Luộc Lá Chanh','NL-RAU-SONG',0.030),('Gà Ta Luộc Lá Chanh','NL-MUOI',0.005),
  -- Cá Trắm Kho Riềng: cá 150g + ba chỉ 30g + muối 5g -> 30 phần
  ('Cá Trắm Kho Riềng','NL-CA-TRAM',0.150),('Cá Trắm Kho Riềng','NL-BA-CHI',0.030),('Cá Trắm Kho Riềng','NL-MUOI',0.005),
  -- Thịt Đông Dưa Cải: ba chỉ 150g + heo xay 50g
  ('Thịt Đông Dưa Cải','NL-BA-CHI',0.150),('Thịt Đông Dưa Cải','NL-HEO-XAY',0.050),
  -- Canh Bóng Thả: bóng bì 20g + nước dùng 300ml + mọc heo xay 30g -> 30 phần
  ('Canh Bóng Thả','NL-BONG-BI',0.020),('Canh Bóng Thả','PREP-PHO',0.300),('Canh Bóng Thả','NL-HEO-XAY',0.030),
  -- Canh Măng Miến Nấu Mọc: măng khô 30g + miến 50g + mọc heo xay 50g -> 30 phần
  ('Canh Măng Miến Nấu Mọc','NL-MANG-KHO',0.030),('Canh Măng Miến Nấu Mọc','NL-MIEN-DONG',0.050),('Canh Măng Miến Nấu Mọc','NL-HEO-XAY',0.050),
  -- Cà Pháo Muối Nén: cà pháo 50g + muối 10g -> 30 phần
  ('Cà Pháo Muối Nén','NL-CA-PHAO',0.050),('Cà Pháo Muối Nén','NL-MUOI',0.010),
  -- Nộm Bò Khô Hoàn Kiếm: bò khô 50g + rau 50g -> 30 phần
  ('Nộm Bò Khô Hoàn Kiếm','NL-BO-KHO',0.050),('Nộm Bò Khô Hoàn Kiếm','NL-RAU-SONG',0.050),
  -- Cà Phê Trứng Hà Nội: cà phê 20g + sữa đặc 20ml + trứng 1 quả
  ('Cà Phê Trứng Hà Nội','NL-CAPHE',0.020),('Cà Phê Trứng Hà Nội','NL-SUA-DAC',0.020),('Cà Phê Trứng Hà Nội','NL-TRUNG-GA',1.000),
  -- Trà: lài/sen/chanh
  ('Trà Nhài','NL-TRA-LAI',0.010),
  ('Trà Sen Tây Hồ','NL-TRA-LAI',0.010),('Trà Sen Tây Hồ','NL-HAT-SEN',0.005),
  ('Trà Chanh Phố Cổ','NL-CHANH',0.050),('Trà Chanh Phố Cổ','NL-TRA-LAI',0.010),('Trà Chanh Phố Cổ','NL-DUONG',0.015),
  -- Nước mơ / sấu ngâm: 50g quả ngâm + đường 10g -> 30 phần
  ('Nước Mơ Ngâm','NL-MO-NGAM',0.050),('Nước Mơ Ngâm','NL-DUONG',0.010),
  ('Nước Sấu Ngâm','NL-SAU-NGAM',0.050),('Nước Sấu Ngâm','NL-DUONG',0.010),
  -- Rượu mơ / nếp: 100ml / phần -> 30 phần
  ('Rượu Mơ Yên Tử','NL-RUOU-MO',0.100),
  ('Rượu Nếp Cái Hoa Vàng','NL-RUOU-NEP',0.100),
  -- Chè Sen Long Nhãn: hạt sen 30g + long nhãn 20g + đường 20g -> 30 phần
  ('Chè Sen Long Nhãn','NL-HAT-SEN',0.030),('Chè Sen Long Nhãn','NL-LONG-NHAN',0.020),('Chè Sen Long Nhãn','NL-DUONG',0.020),
  -- Tào Phớ: đậu nành 50g + đường 20g -> 30 phần
  ('Tào Phớ Nước Đường Hoa Nhài','NL-DAU-NANH',0.050),('Tào Phớ Nước Đường Hoa Nhài','NL-DUONG',0.020),
  -- Xôi Vò Chè Đường: gạo nếp 100g + đậu xanh 40g -> 30 phần
  ('Xôi Vò Chè Đường','NL-GAO-NEP',0.100),('Xôi Vò Chè Đường','NL-DAU-XANH',0.040)
) AS x(dish_name, item_code, qty)
JOIN dishes d ON d.name = x.dish_name AND d.deleted_at IS NULL
JOIN inventory_items i ON i.code = x.item_code
ON CONFLICT (dish_id, inventory_item_id) DO NOTHING;

