-- 部品の商品説明と詳しいスペック。値は、デモ用の架空のものです。version を上げて、カタログを配り直す
alter table parts alter column attributes type varchar(4000);
update parts set attributes = replace(attributes, '{', '{"description": "室内の練習にも使える、いちばん小さい入門機です。軽く扱いやすい構成です。", "specs": "軸間距離: 180 mm\n機体重量: 320 g\n飛行時間: 約 14 分\n最高速度: 時速 45 km\n伝送距離: 2 km", '), version = version + 1
 where part_id = 'QDC_A101';
update parts set attributes = replace(attributes, '{', '{"description": "A101 の積載量を増やした小型機です。小さな荷物や軽いセンサーを運べます。", "specs": "軸間距離: 195 mm\n機体重量: 350 g\n飛行時間: 約 15 分\n最高速度: 時速 48 km\n伝送距離: 2 km", '), version = version + 1
 where part_id = 'QDC_A102';
update parts set attributes = replace(attributes, '{', '{"description": "空撮と点検の両方に使える中型の標準機です。", "specs": "軸間距離: 250 mm\n機体重量: 720 g\n飛行時間: 約 22 分\n最高速度: 時速 60 km\n伝送距離: 5 km", '), version = version + 1
 where part_id = 'QDC_A103';
update parts set attributes = replace(attributes, '{', '{"description": "空撮向けの中型機です。揺れを抑える設定で、映像の撮影に向きます。", "specs": "軸間距離: 260 mm\n機体重量: 760 g\n飛行時間: 約 24 分\n最高速度: 時速 58 km\n伝送距離: 7 km", '), version = version + 1
 where part_id = 'QDC_A104_AC';
update parts set attributes = replace(attributes, '{', '{"description": "設備点検向けの中型機です。積載に余裕があり、風に強い設定です。", "specs": "軸間距離: 280 mm\n機体重量: 820 g\n飛行時間: 約 23 分\n最高速度: 時速 55 km\n伝送距離: 7 km", '), version = version + 1
 where part_id = 'QDC_A104_AT';
update parts set attributes = replace(attributes, '{', '{"description": "業務用の中型機です。長距離の伝送と、安定した飛行を重視しています。", "specs": "軸間距離: 320 mm\n機体重量: 980 g\n飛行時間: 約 28 分\n最高速度: 時速 65 km\n伝送距離: 10 km", '), version = version + 1
 where part_id = 'QDC_A105_Pro01';
update parts set attributes = replace(attributes, '{', '{"description": "大型の業務機です。LiDAR などの計測機器を載せられます。", "specs": "軸間距離: 450 mm\n機体重量: 2,100 g\n飛行時間: 約 32 分\n最高速度: 時速 62 km\n伝送距離: 10 km", '), version = version + 1
 where part_id = 'QDC_A105_Pro02';
update parts set attributes = replace(attributes, '{', '{"description": "大型の業務機です。測量と物資の運搬を想定した構成です。", "specs": "軸間距離: 500 mm\n機体重量: 2,400 g\n飛行時間: 約 34 分\n最高速度: 時速 60 km\n伝送距離: 12 km", '), version = version + 1
 where part_id = 'QDC_A105_Pro03';
update parts set attributes = replace(attributes, '{', '{"description": "最も大きい最上位機です。2,000 g まで積めます。", "specs": "軸間距離: 550 mm\n機体重量: 2,800 g\n飛行時間: 約 36 分\n最高速度: 時速 58 km\n伝送距離: 12 km", '), version = version + 1
 where part_id = 'QDC_A105_Pro04';
update parts set attributes = replace(attributes, '{', '{"description": "小型機用の軽いカーボンフレームです。", "specs": "素材: カーボン 3K\nアーム厚: 3 mm\n重量: 58 g", '), version = version + 1
 where part_id = 'FRAME_S';
update parts set attributes = replace(attributes, '{', '{"description": "中型機用のカーボンフレームです。", "specs": "素材: カーボン 3K\nアーム厚: 4 mm\n重量: 125 g", '), version = version + 1
 where part_id = 'FRAME_M';
update parts set attributes = replace(attributes, '{', '{"description": "大型の業務機用のフレームです。アームは折りたためます。", "specs": "素材: カーボン / アルミ合金\nアーム厚: 6 mm\n重量: 420 g", '), version = version + 1
 where part_id = 'FRAME_L';
update parts set attributes = replace(attributes, '{', '{"description": "小型機用の軽いブラシレスモーターです。", "specs": "サイズ: 1404\n回転数: 3,800 KV\n最大推力: 320 g / 1 個", '), version = version + 1
 where part_id = 'MOTOR_LIGHT';
update parts set attributes = replace(attributes, '{', '{"description": "中型機用の標準ブラシレスモーターです。", "specs": "サイズ: 2207\n回転数: 1,950 KV\n最大推力: 1,100 g / 1 個", '), version = version + 1
 where part_id = 'MOTOR_STD';
update parts set attributes = replace(attributes, '{', '{"description": "大型機用の高出力モーターです。", "specs": "サイズ: 3115\n回転数: 900 KV\n最大推力: 2,600 g / 1 個", '), version = version + 1
 where part_id = 'MOTOR_HEAVY';
update parts set attributes = replace(attributes, '{', '{"description": "小型機用の 3 枚羽根プロペラです。", "specs": "直径: 3 インチ\n羽根: 3 枚\n素材: ポリカーボネート", '), version = version + 1
 where part_id = 'PROP_SMALL';
update parts set attributes = replace(attributes, '{', '{"description": "中型機用の 3 枚羽根プロペラです。", "specs": "直径: 5 インチ\n羽根: 3 枚\n素材: ポリカーボネート", '), version = version + 1
 where part_id = 'PROP_MID';
update parts set attributes = replace(attributes, '{', '{"description": "大型機用の静かな 2 枚羽根プロペラです。", "specs": "直径: 10 インチ\n羽根: 2 枚\n素材: カーボン混合樹脂", '), version = version + 1
 where part_id = 'PROP_LARGE';
update parts set attributes = replace(attributes, '{', '{"description": "小型機用のリチウムポリマーバッテリーです。", "specs": "電圧: 7.4 V\n容量: 850 mAh\n重量: 48 g", '), version = version + 1
 where part_id = 'BATTERY_2S';
update parts set attributes = replace(attributes, '{', '{"description": "中型機用のリチウムポリマーバッテリーです。", "specs": "電圧: 14.8 V\n容量: 1,800 mAh\n重量: 210 g", '), version = version + 1
 where part_id = 'BATTERY_4S';
update parts set attributes = replace(attributes, '{', '{"description": "大型機用の大容量バッテリーです。", "specs": "電圧: 22.2 V\n容量: 6,000 mAh\n重量: 890 g", '), version = version + 1
 where part_id = 'BATTERY_6S';
update parts set attributes = replace(attributes, '{', '{"description": "姿勢の安定と自動の帰還に対応した、基本の制御基板です。", "specs": "CPU: 32 bit 168 MHz\nセンサー: ジャイロ / 気圧", '), version = version + 1
 where part_id = 'FC_BASIC';
update parts set attributes = replace(attributes, '{', '{"description": "センサーを二重化した、業務向けの制御基板です。", "specs": "CPU: 32 bit 480 MHz\nセンサー: ジャイロ 2 / 気圧 2 / 地磁気", '), version = version + 1
 where part_id = 'FC_PRO';
update parts set attributes = replace(attributes, '{', '{"description": "記録と監視に使う固定式のカメラです。", "specs": "解像度: 1920 x 1080 / 60 fps\n画角: 120 度\n重量: 120 g", '), version = version + 1
 where part_id = 'CAMERA_HD';
update parts set attributes = replace(attributes, '{', '{"description": "3 軸ジンバル付きの 4K カメラです。", "specs": "解像度: 3840 x 2160 / 60 fps\nセンサー: 1 インチ\n重量: 380 g", '), version = version + 1
 where part_id = 'CAMERA_4K';
update parts set attributes = replace(attributes, '{', '{"description": "地形と構造物を測る LiDAR です。", "specs": "測定距離: 150 m\n点群: 240,000 点 / 秒\n重量: 450 g", '), version = version + 1
 where part_id = 'SENSOR_LIDAR';
update parts set attributes = replace(attributes, '{', '{"description": "位置の誤差を小さくする測位モジュールです。", "specs": "精度: 水平 2 cm (RTK)\n衛星: GPS / みちびき / GLONASS\n重量: 25 g", '), version = version + 1
 where part_id = 'SENSOR_GPS';
update parts set attributes = replace(attributes, '{', '{"description": "小型と中型のプロペラを守るガードです。", "specs": "対応: 3 から 5 インチ\n素材: ナイロン", '), version = version + 1
 where part_id = 'GUARD_SMALL';
update parts set attributes = replace(attributes, '{', '{"description": "大きいプロペラを守るガードです。", "specs": "対応: 5 から 10 インチ\n素材: ガラス繊維強化ナイロン", '), version = version + 1
 where part_id = 'GUARD_LARGE';
update parts set attributes = replace(attributes, '{', '{"description": "4 つのモーターをまとめて制御する基板です。", "specs": "最大電流: 40 A x 4\n対応電圧: 3S から 6S", '), version = version + 1
 where part_id = 'ESC_40A';
update parts set attributes = replace(attributes, '{', '{"description": "基板を覆う軽いカバーです。", "specs": "素材: TPU\n重量: 12 g", '), version = version + 1
 where part_id = 'CANOPY_LITE';
update parts set attributes = replace(attributes, '{', '{"description": "カメラを取り付けられるカバーです。", "specs": "素材: ポリカーボネート\n重量: 45 g", '), version = version + 1
 where part_id = 'CANOPY_MOUNT';
update parts set attributes = replace(attributes, '{', '{"description": "夜間に機体の向きが分かる LED です。", "specs": "色: RGB\n長さ: 20 cm", '), version = version + 1
 where part_id = 'LED_STRIP';
update parts set attributes = replace(attributes, '{', '{"description": "着陸後に音で場所を知らせるブザーです。", "specs": "音量: 100 dB\n電源: 内蔵電池", '), version = version + 1
 where part_id = 'BUZZER';
update parts set attributes = replace(attributes, '{', '{"description": "映像と飛行記録を保存するカードです。", "specs": "容量: 128 GB\n速度: U3 / V30", '), version = version + 1
 where part_id = 'SD_128';
update parts set attributes = replace(attributes, '{', '{"description": "小型と中型の機体用の着陸マットです。", "specs": "直径: 75 cm\n素材: 防水ナイロン", '), version = version + 1
 where part_id = 'PAD_M';
update parts set attributes = replace(attributes, '{', '{"description": "大型機用の着陸台です。", "specs": "直径: 160 cm\n素材: アルミ枠 / 防水布", '), version = version + 1
 where part_id = 'PAD_L';
update parts set attributes = replace(attributes, '{', '{"description": "スマートフォンをつないで使う送信機です。", "specs": "伝送距離: 2 km\n駆動時間: 約 6 時間", '), version = version + 1
 where part_id = 'RC_BASIC';
update parts set attributes = replace(attributes, '{', '{"description": "画面を内蔵した送信機です。", "specs": "画面: 7 インチ\n伝送距離: 12 km\n駆動時間: 約 4 時間", '), version = version + 1
 where part_id = 'RC_SCREEN';
update parts set attributes = replace(attributes, '{', '{"description": "機体の映像を見ながら操縦するゴーグルです。", "specs": "解像度: 1280 x 960\n遅延: 28 ミリ秒", '), version = version + 1
 where part_id = 'GOGGLES';
update parts set attributes = replace(attributes, '{', '{"description": "小型機用の予備バッテリーです。", "specs": "電圧: 7.4 V\n容量: 850 mAh", '), version = version + 1
 where part_id = 'SPARE_BATTERY_S';
update parts set attributes = replace(attributes, '{', '{"description": "中型と大型の機体用の予備バッテリーです。", "specs": "電圧: 14.8 V / 22.2 V\n容量: 4,000 mAh", '), version = version + 1
 where part_id = 'SPARE_BATTERY_L';
update parts set attributes = replace(attributes, '{', '{"description": "複数のバッテリーを順に充電するハブです。", "specs": "同時接続: 4 本\n出力: 200 W", '), version = version + 1
 where part_id = 'CHARGER_HUB';
update parts set attributes = replace(attributes, '{', '{"description": "小型機と付属品が入る持ち運び用のバッグです。", "specs": "外寸: 30 x 22 x 12 cm\n素材: ポリエステル", '), version = version + 1
 where part_id = 'CASE_S';
update parts set attributes = replace(attributes, '{', '{"description": "衝撃に強いハードケースです。", "specs": "外寸: 62 x 48 x 24 cm\n防水: IP67", '), version = version + 1
 where part_id = 'CASE_L';
update parts set attributes = replace(attributes, '{', '{"description": "故障と破損の修理を 1 年間受けられるサービスです。", "specs": "期間: 1 年\n修理回数: 2 回まで", '), version = version + 1
 where part_id = 'CARE_1Y';
update parts set attributes = replace(attributes, '{', '{"description": "機体の外装をミッドナイトブラックに塗装します。", "specs": "仕上げ: つや消し\n塗料: 耐候性ウレタン", '), version = version + 1
 where part_id = 'COLOR_BLACK';
update parts set attributes = replace(attributes, '{', '{"description": "機体の外装をオーシャンブルーに塗装します。", "specs": "仕上げ: つやあり\n塗料: 耐候性ウレタン", '), version = version + 1
 where part_id = 'COLOR_NAVY';
update parts set attributes = replace(attributes, '{', '{"description": "機体の外装をフォレストグリーンに塗装します。", "specs": "仕上げ: つや消し\n塗料: 耐候性ウレタン", '), version = version + 1
 where part_id = 'COLOR_GREEN';
update parts set attributes = replace(attributes, '{', '{"description": "機体の外装をサンセットオレンジに塗装します。", "specs": "仕上げ: つやあり\n塗料: 耐候性ウレタン", '), version = version + 1
 where part_id = 'COLOR_ORANGE';
update parts set attributes = replace(attributes, '{', '{"description": "機体の外装をチタンシルバーに塗装します。", "specs": "仕上げ: 金属調\n塗料: 耐候性ウレタン", '), version = version + 1
 where part_id = 'COLOR_SILVER';
