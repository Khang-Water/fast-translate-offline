# EN->VI ONNX Int8 Parity Probe

| # | Category | Variant | Input | ONNX int8 greedy | HF greedy | Exact |
|---:|---|---|---|---|---|---|
| 1 | greeting | original | Hello, how are you today? | Xin chào, hôm nay anh thế nào? | Xin chào, hôm nay anh thế nào? | True |
| 2 | greeting | asr_lower | hello, how are you today? | Xin chào, hôm nay anh thế nào? | Xin chào, hôm nay anh thế nào? | True |
| 3 | greeting | app_like_preprocess | Hello, how are you today? | Xin chào, hôm nay anh thế nào? | Xin chào, hôm nay anh thế nào? | True |
| 4 | temporal-single | original | Tomorrow. | Ngày mai. | Ngày mai. | True |
| 5 | temporal-single | asr_lower | tomorrow | Ngày mai | Ngày mai | True |
| 6 | temporal-single | app_like_preprocess | Tomorrow | Ngày mai | Ngày mai | True |
| 7 | asr-noisy | original | i want to book a table for two at seven thirty | Tôi muốn đặt bàn cho hai người lúc bảy giờ rưỡi. | Tôi muốn đặt bàn cho hai người lúc bảy giờ 30. | False |
| 8 | asr-noisy | asr_lower | i want to book a table for two at seven thirty | Tôi muốn đặt bàn cho hai người lúc bảy giờ rưỡi. | Tôi muốn đặt bàn cho hai người lúc bảy giờ 30. | False |
| 9 | asr-noisy | app_like_preprocess | I want to book a table for two at 7:30 | Tôi muốn đặt bàn cho hai người lúc 7 giờ 30. | Tôi muốn đặt bàn cho hai người lúc 7 giờ 30. | True |
| 10 | app-command | original | Please translate this sentence into Vietnamese. | Xin hãy dịch câu này sang tiếng Việt. | Xin hãy dịch câu này sang tiếng Việt. | True |
| 11 | app-command | asr_lower | please translate this sentence into vietnamese | Xin hãy dịch câu này thành chữ vitnamese | Xin hãy dịch câu này thành chữ vitnamese | True |
| 12 | app-command | app_like_preprocess | Please translate this sentence into vietnamese | Xin hãy dịch câu này thành chữ vitnamese | Xin hãy dịch câu này thành chữ vitnamese | True |
| 13 | travel | original | The train was delayed because of heavy rain in Da Nang. | Tàu bị trì hoãn vì mưa lớn ở Đà Nam. | Tàu bị trì hoãn vì mưa lớn ở Đà Nẵng. | False |
| 14 | travel | asr_lower | the train was delayed because of heavy rain in da nang | Tàu bị trì hoãn vì mưa lớn ở da nang | Tàu bị trì hoãn vì mưa lớn ở Đà Nẵng | False |
| 15 | travel | app_like_preprocess | The train was delayed because of heavy rain in da nang | Tàu bị trì hoãn vì mưa lớn ở da nang | Tàu bị trì hoãn vì mưa lớn ở Đà Nẵng | False |
| 16 | medical | original | Patient 247 is a 28-year-old man living in Binh Thanh District, Ho Chi Minh City. | Bệnh nhân 247 là một người đàn ông 28 tuổi sống ở huyện Binh Thanh, Thành phố Hồ Chí Minh. | Bệnh nhân 247 là một người đàn ông 28 tuổi sống ở huyện Bình Thanh, Thành phố Hồ Chí Minh. | False |
| 17 | medical | asr_lower | patient 247 is a 28-year-old man living in binh thanh district, ho chi minh city | Bệnh nhân 247 là một người đàn ông 28 tuổi sống ở quận binh chủng, thành phố ho chimig | Bệnh nhân 247 tuổi là một người đàn ông 28 tuổi sống ở quận binh thanh, thành phố ho chi minh | False |
| 18 | medical | app_like_preprocess | Patient 247 is a 28-year-old man living in binh thanh district, ho chi minh city | Bệnh nhân 247 là một người đàn ông 28 tuổi sống ở quận binh chủng, thành phố ho chimig | Bệnh nhân 247 là một người đàn ông 28 tuổi sống ở quận binh thanh, thành phố ho chi minh | False |
| 19 | legal-news | original | The court ordered all legal entities liquidated and their properties confiscated. | Toà án ra lệnh thanh lý tất cả các thực thể pháp lý và tịch thu tài sản của họ. | Toà án ra lệnh thanh lý tất cả các thực thể pháp lý và tịch thu tài sản của họ. | True |
| 20 | legal-news | asr_lower | the court ordered all legal entities liquidated and their properties confiscated | Toà án ra lệnh thanh lý tất cả các đơn vị pháp lý và tịch thu tài sản của họ | Toà án ra lệnh thanh lý tất cả các đơn vị pháp lý và tịch thu tài sản của họ | True |
| 21 | legal-news | app_like_preprocess | The court ordered all legal entities liquidated and their properties confiscated | Toà án ra lệnh thanh lý tất cả các thực thể pháp lý và tịch thu tài sản của họ | Toà án ra lệnh thanh lý tất cả các đơn vị pháp lý và tịch thu tài sản của họ | False |
| 22 | tech | original | The app runs speech recognition, machine translation, and text to speech on the phone. | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát biểu trên điện thoại. | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát biểu trên điện thoại. | True |
| 23 | tech | asr_lower | the app runs speech recognition, machine translation, and text to speech on the phone | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát âm trên điện thoại | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát biểu trên điện thoại | False |
| 24 | tech | app_like_preprocess | The app runs speech recognition, machine translation, and text to speech on the phone | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát biểu trên điện thoại | Ứng dụng chạy nhận dạng giọng nói, dịch máy và văn bản đến phát biểu trên điện thoại | True |
| 25 | edge | original | Don't turn off the microphone until the recording is finished. | Đừng tắt micro cho đến khi đoạn ghi âm kết thúc. | Đừng tắt micro cho đến khi quá trình ghi âm kết thúc. | False |
| 26 | edge | asr_lower | don't turn off the microphone until the recording is finished | Đừng tắt micro cho đến khi ghi âm xong. | Đừng tắt micro cho đến khi ghi âm xong. | True |
| 27 | edge | app_like_preprocess | Don't turn off the microphone until the recording is finished | Đừng tắt micro cho đến khi đoạn ghi âm kết thúc. | Đừng tắt micro cho đến khi đoạn ghi âm kết thúc. | True |
