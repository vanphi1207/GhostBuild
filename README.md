# GhostBuild

Plugin Paper (1.21.4+ và 26.x): người chơi đặt hình chiếu từ file `.schem` rồi tự xây, không cần mod.

## Cài đặt
1. Chép jar GhostBuild và WorldEdit (hoặc FAWE) vào `plugins/`.
2. Tùy chọn: WorldGuard, GriefPrevention (16.18.x), PacketEvents 2.14.0 (camera khi ngắm).
3. Khởi động server. Lần đầu cần mạng để tải thư viện database.
4. Chép file `.schem` vào `plugins/GhostBuild/schematics/`, rồi `/gb admin add <id> <file.schem>`.

## Cấp quyền dùng bản thiết kế
- Permission `ghostbuild.blueprint.<id>`, hoặc lệnh console `gb admin give <người chơi> <id> [số lượt]`.
- Thu hồi quyền cấp bằng lệnh: `gb admin revoke <người chơi> <id>`.

## Lệnh
| Lệnh | Tác dụng |
|---|---|
| `/gb list` | Bản thiết kế đang có |
| `/gb place <id> [new]` | Đặt, rồi ngắm vị trí |
| `/gb confirm` | Chốt (bản giới hạn lượt tốn 1 lượt) |
| `/gb move [hướng] [số]` | Ngắm lại, hoặc dịch từng ô |
| `/gb rotate`, `/gb mirror x\|z\|none` | Xoay, lật |
| `/gb layer up\|down\|all\|<số>` | Chọn tầng |
| `/gb materials [trang]`, `/gb progress` | Vật liệu, tiến độ (chờ 2 giây giữa hai lần) |
| `/gb easy`, `/gb chest [clear]`, `/gb auto` | Easy Place, rương, tự động xây |
| `/gb remove` | Gỡ hình chiếu |
| `/gb admin add\|info\|usage\|give\|revoke\|stats\|reload` | Quản trị |

Khi đang ngắm: chuột phải hoặc F chốt, chuột trái hủy, Shift + lăn xoay. Với camera packet: lăn để zoom, Q cũng hủy.

## Permission
| Permission | Mặc định |
|---|---|
| `ghostbuild.use`, `.easyplace`, `.autobuild`, `.overview` | mọi người |
| `ghostbuild.admin`, `ghostbuild.bypass.protection` | op |

## Cấu hình chính (`config.yml`)
| Mục | Nội dung |
|---|---|
| `performance` | Giới hạn hình chiếu, số người, tự giảm tải |
| `ownership.usage` | Giới hạn số lượt đặt |
| `aim` | Kiểu xem trước, viền sáng, camera `packet`, `teleport` hoặc `off` |
| `protection`, `easyplace`, `autobuild` | Bật tắt và giới hạn từng tính năng |

Config cũ thiếu mục mới sẽ chạy bằng giá trị mặc định. Sau khi sửa dùng `/gb admin reload`; đổi database phải khởi động lại.

## Vùng bảo vệ
WorldGuard và GriefPrevention được kiểm tra sẵn. Plugin khác nghe `PlacementCheckEvent` và hủy event để từ chối.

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

## Sao lưu và nâng cấp
Tắt server, sao chép `plugins/GhostBuild/` (MySQL sao lưu riêng), rồi mới thay jar. Lỗi sau nâng cấp: trả lại jar và dữ liệu cũ.

## Build
    ./gradlew build     # jar ở paper/build/libs
