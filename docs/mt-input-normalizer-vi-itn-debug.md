# VI MT Input Normalizer Debug

## Confirmed Cases
- `ngày mười hai tháng sáu năm hai không hai sáu` -> `June 12, 2026`
- `tháng sáu ngày mười hai năm hai không hai sáu` -> `June 12, 2026`
- `gọi không chín một hai ba bốn năm sáu bảy` -> `gọi 091234567`
- `tôi có hai người` -> `tôi có 2 người`
- `tôi thấy hai con mèo` stays unchanged.

## Rule Policy
- Convert dates/times/years before MT because MT often mistranslates spoken-number years.
- Convert phone-like digit runs only when length is at least 7 digits.
- Convert safe cardinals only before known followers such as `người`, `lần`, `phút`, `giây`.
- Do not globally convert every number word; that would damage natural Vietnamese sentences.

## Verification
- Targeted tests pass in `MtInputNormalizerTest`.
- Full suite currently has unrelated pre-existing failures in English normalization expectations.
