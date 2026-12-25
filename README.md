# GhostBuild

## Easy Place và rương
- `/gb easy` bật hoặc tắt. Cầm một vật bất kỳ, chuột phải vào ô hình chiếu để đặt đúng block và hướng.
- `/gb chest` khi nhìn vào rương để liên kết hoặc bỏ liên kết, `/gb chest clear` để bỏ hết.
- Liên kết được lưu trong database, giữ qua thoát game và khởi động lại. Rương bị phá thì liên kết tự mất.
- Vật liệu lấy từ túi trước, rồi tới rương. Vật phẩm có tên hoặc dữ liệu riêng không bị dùng.
- Nước, dung nham, cây trong chậu, đất đã xới phải tự làm.
- Permission `ghostbuild.easyplace`, mặc định mọi người. Tắt toàn server bằng `easyplace.enabled: false`.

## Tự động xây
- Chốt hình chiếu, `/gb chest` vào các rương cần dùng, rồi `/gb auto` để bật hoặc tắt.
- Xây từ tầng thấp lên, chỉ lấy vật liệu trong rương đã liên kết (kể cả khi đang Creative).
- Hết đồ thì chờ, bỏ thêm vào rương là xây tiếp. Thoát game thì auto tắt, vào lại gõ `/gb auto`.
- Giới hạn tải trong mục `autobuild` của config, tự chậm hoặc dừng theo `performance.throttle`.
- Permission `ghostbuild.autobuild`, mặc định mọi người.

## Thoát game
- Hình chiếu đã chọn vị trí được cất vào database và hiện lại khi vào lại, kể cả sau khi khởi động lại server.
- Quá `performance.placements.offline-keep-minutes` (mặc định 24 giờ) thì xóa hẳn. Vị trí đã trừ lượt vẫn còn, dùng `/gb place <id>`.
- Không cất: đang ngắm lần đầu, công trình đã xong, đã `/gb remove` hoặc bị gỡ do không hoạt động.
