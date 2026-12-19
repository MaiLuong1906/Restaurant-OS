-- Seed 2 suppliers, 13 inventory items, and BOM (dish_recipes) for Restaurant OS

-- 1. Suppliers
INSERT INTO suppliers (id, name, phone, is_active)
SELECT '11111111-1111-1111-1111-111111111001'::uuid, 'NCC Thực Phẩm Miền Trung', '0900000001', TRUE
WHERE NOT EXISTS (SELECT 1 FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung');

INSERT INTO suppliers (id, name, phone, is_active)
SELECT '11111111-1111-1111-1111-111111111002'::uuid, 'Chợ Hàn — Sạp Rau Củ', '0900000002', TRUE
WHERE NOT EXISTS (SELECT 1 FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ');

-- 2. Inventory Items (13 items)
INSERT INTO inventory_items (code, name, unit, minimum_threshold, cost_per_unit, current_stock, preferred_supplier_id)
VALUES
    ('NL-BO-NAM',   'Thịt bò nạm',    'kg',  5.000, 280000, 20.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-XUONG-BO', 'Xương bò',       'kg',  5.000,  90000, 15.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-BANH-PHO', 'Bánh phở tươi',  'kg',  3.000,  25000, 10.000, (SELECT id FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ' LIMIT 1)),
    ('NL-BA-CHI',   'Thịt ba chỉ',    'kg',  5.000, 180000, 12.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-BUN',      'Bún tươi',       'kg',  3.000,  18000,  8.000, (SELECT id FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ' LIMIT 1)),
    ('NL-RAU-SONG', 'Rau sống',       'kg',  3.000,  40000,  6.000, (SELECT id FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ' LIMIT 1)),
    ('NL-CAPHE',    'Cà phê Robusta', 'kg',  2.000, 180000,  6.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-MUOI',     'Muối biển',      'kg',  1.000,  15000,  3.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-SUA-DAC',  'Sữa đặc',        'lít', 2.000,  65000, 10.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-TRA-LAI',  'Trà lài',        'kg',  1.000, 220000,  0.500, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-MANG-CAU', 'Mãng cầu xiêm',  'kg',  3.000,  60000,  8.000, (SELECT id FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ' LIMIT 1)),
    ('NL-HEO-XAY',  'Thịt heo xay',   'kg',  5.000, 140000, 10.000, (SELECT id FROM suppliers WHERE name = 'NCC Thực Phẩm Miền Trung' LIMIT 1)),
    ('NL-SA',       'Sả cây',         'kg',  2.000,  30000,  5.000, (SELECT id FROM suppliers WHERE name = 'Chợ Hàn — Sạp Rau Củ' LIMIT 1))
ON CONFLICT (name) DO NOTHING;

-- 3. BOM (dish_recipes)
INSERT INTO dish_recipes (dish_id, inventory_item_id, quantity_required, gross_quantity, net_quantity, waste_percentage)
SELECT d.id, i.id, v.qty, v.qty, v.qty, 0.00
FROM (VALUES
    ('Phở Bò Đặc Biệt',    'NL-BO-NAM',   0.150),
    ('Phở Bò Đặc Biệt',    'NL-BANH-PHO', 0.200),
    ('Phở Bò Đặc Biệt',    'NL-XUONG-BO', 0.300),
    ('Bún Chả Hà Nội',     'NL-BA-CHI',   0.150),
    ('Bún Chả Hà Nội',     'NL-BUN',      0.200),
    ('Bún Chả Hà Nội',     'NL-RAU-SONG', 0.050),
    ('Cà Phê Muối Xứ Huế', 'NL-CAPHE',    0.020),
    ('Cà Phê Muối Xứ Huế', 'NL-MUOI',     0.005),
    ('Cà Phê Muối Xứ Huế', 'NL-SUA-DAC',  0.030),
    ('Trà Mãng Cầu Đắk Lắk', 'NL-TRA-LAI',  0.010),
    ('Trà Mãng Cầu Đắk Lắk', 'NL-MANG-CAU', 0.150),
    ('Nem Lụi Nướng Sả',   'NL-HEO-XAY',  0.120),
    ('Nem Lụi Nướng Sả',   'NL-SA',       0.020)
) AS v(dish_name, item_code, qty)
JOIN dishes d ON d.name = v.dish_name
JOIN inventory_items i ON i.code = v.item_code
ON CONFLICT (dish_id, inventory_item_id) DO NOTHING;
