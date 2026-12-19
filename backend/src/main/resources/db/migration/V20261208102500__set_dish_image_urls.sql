-- Set image_url for the 5 seeded dishes using public Supabase Storage URLs
UPDATE dishes SET image_url = 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/nem-lui-nuong-sa.webp' WHERE name = 'Nem Lụi Nướng Sả';
UPDATE dishes SET image_url = 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/ca-phe-muoi-xu-hue.webp' WHERE name = 'Cà Phê Muối Xứ Huế';
UPDATE dishes SET image_url = 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/tra-mang-cau-dak-lak.webp' WHERE name = 'Trà Mãng Cầu Đắk Lắk';
UPDATE dishes SET image_url = 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/bun-cha-ha-noi.webp' WHERE name = 'Bún Chả Hà Nội';
UPDATE dishes SET image_url = 'https://dnkgjuyrygvvzrdgvcuu.supabase.co/storage/v1/object/public/restaurant-dishes/pho-bo-dac-biet.webp' WHERE name = 'Phở Bò Đặc Biệt';
