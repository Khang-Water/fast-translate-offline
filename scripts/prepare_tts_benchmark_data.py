#!/usr/bin/env python3
"""Generate the EN/VI TTS benchmark text manifest.

The script is intentionally stdlib-only so the corpus can be regenerated on a
fresh checkout without installing the TTS runtime dependencies.
"""

from __future__ import annotations

import argparse
import csv
from pathlib import Path


FIELDS = ["language", "text_id", "text", "domain", "length_class", "char_count", "word_count"]


RAW_CORPUS = r"""
EN|en_gen_s_001|general|short|Hello, how are you today?
EN|en_gen_s_002|general|short|Please speak more slowly.
EN|en_gen_s_003|general|short|I need to see a doctor.
EN|en_gen_s_004|general|short|Where is the nearest exit?
EN|en_gen_s_005|general|short|The weather is beautiful today.
EN|en_gen_m_001|general|medium|Could you please repeat that last sentence? I did not quite understand what you were saying.
EN|en_gen_m_002|general|medium|The translation system will process your speech and play back the result in the target language.
EN|en_gen_m_003|general|medium|Please wait a moment while the application loads the language model into memory.
EN|en_gen_m_004|general|medium|I would like to book a table for two people at seven o'clock this evening, please.
EN|en_gen_m_005|general|medium|The meeting has been rescheduled to Thursday afternoon at three thirty in the conference room.
EN|en_num_s_001|numbers|short|Call 911 immediately.
EN|en_num_s_002|numbers|short|It costs twenty-four dollars and ninety-nine cents.
EN|en_num_s_003|numbers|short|My phone number is 555-0192.
EN|en_num_s_004|numbers|short|Floor 3, Room 14B.
EN|en_num_s_005|numbers|short|The temperature is minus 7 degrees.
EN|en_num_m_001|numbers|medium|The flight departs at 14:30 from terminal 3 on January 15th, 2026, and arrives at 22:45 local time.
EN|en_num_m_002|numbers|medium|The invoice total is $1,249.50, with a 15% discount applied to the subtotal of $1,470.00.
EN|en_num_m_003|numbers|medium|According to the 2024 census, the population reached 8.2 billion people worldwide.
EN|en_num_m_004|numbers|medium|The package weighs 3.5 kilograms and will be delivered within 2 to 5 business days.
EN|en_num_m_005|numbers|medium|Please dial extension 4421 to reach the support team, available from 8 AM to 6 PM weekdays.
EN|en_pun_s_001|punctuation|short|Wait! Is that correct?
EN|en_pun_s_002|punctuation|short|Yes, that's right. No problem.
EN|en_pun_s_003|punctuation|short|Really? Are you sure?
EN|en_pun_s_004|punctuation|short|Stop! Don't move.
EN|en_pun_s_005|punctuation|short|Hello? Can you hear me?
EN|en_pun_m_001|punctuation|medium|First, open the app; then, tap the microphone icon, and finally, speak clearly into the device.
EN|en_pun_m_002|punctuation|medium|The office is closed on Saturdays, Sundays, and public holidays; please call back on a weekday.
EN|en_pun_m_003|punctuation|medium|To confirm your order: two coffees, one sandwich, and a bottle of water - is that correct?
EN|en_pun_m_004|punctuation|medium|Dear Mr. Johnson, thank you for your inquiry. We will respond within three business days.
EN|en_pun_m_005|punctuation|medium|Warning: this action cannot be undone. Are you sure you want to proceed? Press OK to confirm.
EN|en_cmp_s_001|compound|short|Call Dr. Smith at 3 PM.
EN|en_cmp_s_002|compound|short|Buy 2 tickets for $50 each!
EN|en_cmp_s_003|compound|short|Flight AA401 departs at 06:15.
EN|en_cmp_s_004|compound|short|Room 302 costs $99 per night.
EN|en_cmp_s_005|compound|short|Submit form B-7 by Friday.
EN|en_cmp_m_001|compound|medium|On December 25th, 2025, approximately 1,500 guests attended the ceremony at 120 Fifth Avenue, lasting from 6:00 PM until midnight.
EN|en_cmp_m_002|compound|medium|Items priced above $500.00 require manager approval; contact extension 2200 for orders placed after 5 PM.
EN|en_cmp_m_003|compound|medium|The 3rd quarterly report, published on September 30th, shows a 12.5% increase in revenue compared to Q2.
EN|en_cmp_m_004|compound|medium|Dr. Chen sees patients at 9:15 AM, 11:00 AM, and 2:30 PM; call 800-555-0134 to confirm your slot.
EN|en_cmp_m_005|compound|medium|Flight VN214 from Ho Chi Minh City arrives at Gate 7B at 14:55; passengers connecting to Seoul proceed to Terminal 2.
EN|en_abrv_s_001|abbreviations|short|Contact the WHO immediately.
EN|en_abrv_s_002|abbreviations|short|The FBI launched an investigation.
EN|en_abrv_s_003|abbreviations|short|Use HTTPS for all requests.
EN|en_abrv_s_004|abbreviations|short|AI is changing everything.
EN|en_abrv_s_005|abbreviations|short|Send it via FTP or SSH.
EN|en_abrv_m_001|abbreviations|medium|The CEO of NASA announced that the ISS will be decommissioned by 2030 and replaced with a new LEO platform.
EN|en_abrv_m_002|abbreviations|medium|Please submit your CV and cover letter to HR by EOD Friday; interviews will be scheduled via Zoom or MS Teams.
EN|en_abrv_m_003|abbreviations|medium|The API documentation for the SDK is available at our GitHub repository under the MIT license.
EN|en_abrv_m_004|abbreviations|medium|WHO and UNICEF reported that global vaccination rates improved by 8% in the Q3 report published by the UN.
EN|en_abrv_m_005|abbreviations|medium|The IT department recommends updating your VPN client and enabling 2FA on all company SSO accounts immediately.
EN|en_prn_s_001|proper_names|short|Call John Smith now.
EN|en_prn_s_002|proper_names|short|Meet Sarah at Chicago O'Hare.
EN|en_prn_s_003|proper_names|short|Ask Dr. Emily Watson.
EN|en_prn_s_004|proper_names|short|Book the Marriott in Boston.
EN|en_prn_s_005|proper_names|short|Contact Senator Mike Lee.
EN|en_prn_m_001|proper_names|medium|Professor Elizabeth Carter from Oxford University will deliver the keynote at the annual IEEE conference in Seattle.
EN|en_prn_m_002|proper_names|medium|Please forward the documents to Michael Chen at Goldman Sachs before the New York Stock Exchange opens.
EN|en_prn_m_003|proper_names|medium|Captain James Rivera of the USS Constellation will attend the ceremony at Pearl Harbor on Friday morning.
EN|en_prn_m_004|proper_names|medium|The Eiffel Tower in Paris attracts over 7 million visitors annually, making it the most visited paid monument in the world.
EN|en_prn_m_005|proper_names|medium|Dr. Amara Osei of Johns Hopkins University published a groundbreaking paper on CRISPR gene editing in Nature last month.
VI|vi_gen_s_001|general|short|Xin chào, bạn có khỏe không?
VI|vi_gen_s_002|general|short|Tôi cần giúp đỡ ngay.
VI|vi_gen_s_003|general|short|Bệnh viện ở đâu vậy?
VI|vi_gen_s_004|general|short|Thời tiết hôm nay đẹp quá.
VI|vi_gen_s_005|general|short|Cảm ơn bạn rất nhiều.
VI|vi_gen_m_001|general|medium|Hệ thống dịch thuật sẽ xử lý giọng nói của bạn và phát lại kết quả bằng ngôn ngữ đích.
VI|vi_gen_m_002|general|medium|Vui lòng chờ một chút trong khi ứng dụng tải mô hình ngôn ngữ vào bộ nhớ.
VI|vi_gen_m_003|general|medium|Tôi muốn đặt bàn cho hai người vào lúc bảy giờ tối nay, làm ơn cho tôi biết còn chỗ không.
VI|vi_gen_m_004|general|medium|Cuộc họp đã được dời sang chiều thứ Năm lúc ba giờ rưỡi tại phòng hội nghị tầng ba.
VI|vi_gen_m_005|general|medium|Bạn có thể lặp lại câu đó không? Tôi không nghe rõ lắm vì đường truyền bị gián đoạn.
VI|vi_num_s_001|numbers|short|Gọi 113 ngay lập tức.
VI|vi_num_s_002|numbers|short|Giá là hai trăm năm mươi nghìn đồng.
VI|vi_num_s_003|numbers|short|Số điện thoại là 0912-345-678.
VI|vi_num_s_004|numbers|short|Tầng 5, phòng 14B.
VI|vi_num_s_005|numbers|short|Nhiệt độ âm bảy độ C.
VI|vi_num_m_001|numbers|medium|Chuyến bay khởi hành lúc 14 giờ 30 từ cổng số 3 vào ngày 15 tháng 1 năm 2026 và hạ cánh lúc 22 giờ 45.
VI|vi_num_m_002|numbers|medium|Tổng hóa đơn là một triệu hai trăm bốn mươi chín nghìn năm trăm đồng, đã bao gồm thuế VAT mười phần trăm.
VI|vi_num_m_003|numbers|medium|Theo thống kê năm 2024, dân số Việt Nam đạt khoảng 98,5 triệu người, tăng 0,9% so với năm trước.
VI|vi_num_m_004|numbers|medium|Kiện hàng nặng 3,5 kilôgam và sẽ được giao trong vòng từ 2 đến 5 ngày làm việc kể từ ngày đặt hàng.
VI|vi_num_m_005|numbers|medium|Vui lòng gọi số máy lẻ 4421 để liên hệ bộ phận hỗ trợ, làm việc từ 8 giờ đến 18 giờ các ngày trong tuần.
VI|vi_pun_s_001|punctuation|short|Dừng lại! Đừng cử động.
VI|vi_pun_s_002|punctuation|short|Thật sao? Bạn có chắc không?
VI|vi_pun_s_003|punctuation|short|Xin lỗi, tôi không hiểu.
VI|vi_pun_s_004|punctuation|short|Cẩn thận! Đường trơn đấy.
VI|vi_pun_s_005|punctuation|short|Alô? Bạn nghe thấy không?
VI|vi_pun_m_001|punctuation|medium|Đầu tiên, mở ứng dụng; sau đó, chạm vào biểu tượng micrô; cuối cùng, nói rõ ràng vào thiết bị.
VI|vi_pun_m_002|punctuation|medium|Văn phòng đóng cửa vào thứ Bảy, Chủ Nhật và các ngày lễ; vui lòng gọi lại vào ngày làm việc.
VI|vi_pun_m_003|punctuation|medium|Để xác nhận đơn hàng: hai ly cà phê, một bánh mì và một chai nước - vậy có đúng không?
VI|vi_pun_m_004|punctuation|medium|Kính gửi anh Minh, cảm ơn anh đã liên hệ. Chúng tôi sẽ phản hồi trong vòng ba ngày làm việc.
VI|vi_pun_m_005|punctuation|medium|Cảnh báo: thao tác này không thể hoàn tác. Bạn có chắc muốn tiếp tục không? Nhấn OK để xác nhận.
VI|vi_cmp_s_001|compound|short|Gọi bác sĩ Hùng lúc 3 giờ chiều.
VI|vi_cmp_s_002|compound|short|Mua 2 vé, mỗi vé 150 nghìn đồng!
VI|vi_cmp_s_003|compound|short|Chuyến VN401 khởi hành lúc 06:15.
VI|vi_cmp_s_004|compound|short|Phòng 302 giá 990 nghìn mỗi đêm.
VI|vi_cmp_s_005|compound|short|Nộp mẫu B-7 trước thứ Sáu.
VI|vi_cmp_m_001|compound|medium|Vào ngày 25 tháng 12 năm 2025, khoảng 1.500 khách tham dự lễ kỷ niệm tại số 120 đường Lê Lợi, kéo dài từ 18 giờ đến nửa đêm.
VI|vi_cmp_m_002|compound|medium|Lưu ý rằng các mặt hàng có giá trên 500 nghìn đồng cần quản lý phê duyệt; liên hệ số máy lẻ 2200 cho đơn hàng sau 17 giờ.
VI|vi_cmp_m_003|compound|medium|Báo cáo quý 3, công bố ngày 30 tháng 9, cho thấy doanh thu tăng 12,5% so với quý 2 cùng kỳ năm ngoái.
VI|vi_cmp_m_004|compound|medium|Bác sĩ Lan khám lúc 9:15, 11:00 và 14:30; gọi 1800-599-920 để xác nhận lịch hẹn của bạn.
VI|vi_cmp_m_005|compound|medium|Chuyến VN214 từ Thành phố Hồ Chí Minh đến cổng 7B lúc 14:55; hành khách nối chuyến đến Seoul đến Terminal 2.
VI|vi_abrv_s_001|abbreviations|short|Liên hệ WHO ngay.
VI|vi_abrv_s_002|abbreviations|short|AI đang thay đổi mọi thứ.
VI|vi_abrv_s_003|abbreviations|short|Dùng HTTPS cho mọi kết nối.
VI|vi_abrv_s_004|abbreviations|short|UBND phường đã thông báo.
VI|vi_abrv_s_005|abbreviations|short|Gửi qua FTP hoặc SSH.
VI|vi_abrv_m_001|abbreviations|medium|Giám đốc NASA thông báo rằng Trạm Vũ trụ ISS sẽ ngừng hoạt động vào năm 2030 và được thay bằng nền tảng LEO mới.
VI|vi_abrv_m_002|abbreviations|medium|Vui lòng nộp CV và thư xin việc cho bộ phận HR trước cuối ngày thứ Sáu; phỏng vấn sẽ được sắp xếp qua Zoom hoặc Microsoft Teams.
VI|vi_abrv_m_003|abbreviations|medium|Tài liệu API cho SDK có sẵn trên kho GitHub của chúng tôi theo giấy phép MIT.
VI|vi_abrv_m_004|abbreviations|medium|WHO và UNICEF báo cáo tỷ lệ tiêm chủng toàn cầu tăng 8% trong quý 3, được công bố bởi LHQ.
VI|vi_abrv_m_005|abbreviations|medium|Bộ phận CNTT khuyến nghị cập nhật VPN và bật xác thực 2FA trên tất cả tài khoản SSO của công ty ngay lập tức.
VI|vi_prn_s_001|proper_names|short|Gọi cho anh Nguyễn Văn An ngay.
VI|vi_prn_s_002|proper_names|short|Gặp chị Trần Thị Mai ở Hà Nội.
VI|vi_prn_s_003|proper_names|short|Hỏi bác sĩ Lê Minh Tuấn.
VI|vi_prn_s_004|proper_names|short|Đặt khách sạn Mường Thanh, Đà Nẵng.
VI|vi_prn_s_005|proper_names|short|Liên hệ giáo sư Phạm Thị Hoa.
VI|vi_prn_m_001|proper_names|medium|Giáo sư Nguyễn Thị Lan từ Đại học Quốc gia Hà Nội sẽ phát biểu chính tại hội nghị quốc tế về trí tuệ nhân tạo ở Thành phố Hồ Chí Minh.
VI|vi_prn_m_002|proper_names|medium|Vui lòng chuyển tài liệu cho anh Trần Minh Khoa tại Vietcombank trước khi Sở Giao dịch Chứng khoán Hà Nội mở cửa.
VI|vi_prn_m_003|proper_names|medium|Thủ tướng Phạm Minh Chính đã làm việc với đại diện tỉnh Bình Dương về các dự án đầu tư hạ tầng.
VI|vi_prn_m_004|proper_names|medium|Vịnh Hạ Long ở tỉnh Quảng Ninh đón hơn 4 triệu lượt khách mỗi năm và được UNESCO công nhận là Di sản Thiên nhiên Thế giới.
VI|vi_prn_m_005|proper_names|medium|Tiến sĩ Hoàng Đức Minh từ Bệnh viện Chợ Rẫy công bố nghiên cứu về điều trị ung thư gan trên tạp chí y khoa quốc tế.
VI|vi_ton_s_001|vi_tones|short|Ba bà bảo bã bá bạ.
VI|vi_ton_s_002|vi_tones|short|Sữa bò ngon và bổ dưỡng.
VI|vi_ton_s_003|vi_tones|short|Cỗ xe cũ đỗ dưới gốc cây.
VI|vi_ton_s_004|vi_tones|short|Mã ngựa chạy trên cánh đồng.
VI|vi_ton_s_005|vi_tones|short|Bầu trời xanh ngắt, gió mát lạnh.
VI|vi_ton_m_001|vi_tones|medium|Bầu trời xanh ngắt và những đám mây trắng trôi bồng bềnh khiến tôi cảm thấy thư thái và bình yên trong lòng.
VI|vi_ton_m_002|vi_tones|medium|Bà ngoại tôi thường kể chuyện cổ tích mỗi tối trước khi ngủ để dỗ các cháu vào giấc ngủ ngon lành.
VI|vi_ton_m_003|vi_tones|medium|Mùa hè ở miền Trung nắng nóng và gió Lào thổi mạnh khiến người ta cảm thấy mệt mỏi và khó chịu.
VI|vi_ton_m_004|vi_tones|medium|Những tiếng chim hót líu lo trong vườn cây xanh mát vào buổi sáng sớm làm tôi quên đi mọi lo lắng.
VI|vi_ton_m_005|vi_tones|medium|Chị gái tôi đã học xong đại học và tìm được việc làm tốt ở Thành phố Hồ Chí Minh vào năm ngoái.
""".strip()


def count_words(text: str) -> int:
    return len([word for word in text.split() if word])


def build_entries() -> list[dict[str, str | int]]:
    entries: list[dict[str, str | int]] = []
    seen: set[str] = set()
    for line in RAW_CORPUS.splitlines():
        language, text_id, domain, length_class, text = line.split("|", 4)
        if text_id in seen:
            raise ValueError(f"Duplicate text_id: {text_id}")
        seen.add(text_id)
        entries.append(
            {
                "language": language,
                "text_id": text_id,
                "text": text,
                "domain": domain,
                "length_class": length_class,
                "char_count": len(text),
                "word_count": count_words(text),
            }
        )
    return entries


def write_manifest(path: Path, entries: list[dict[str, str | int]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=FIELDS)
        writer.writeheader()
        writer.writerows(entries)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=Path("benchmark/manifests/tts_manifest.csv"))
    args = parser.parse_args()
    entries = build_entries()
    write_manifest(args.out, entries)
    print(f"Wrote {len(entries)} rows to {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
