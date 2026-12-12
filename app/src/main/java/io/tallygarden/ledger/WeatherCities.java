package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class WeatherCities {
    private static final List<WeatherStore.City> CITIES = Collections.unmodifiableList(java.util.Arrays.asList(
            city("北京", "北京", "beijing", 39.9042, 116.4074),
            city("上海", "上海", "shanghai", 31.2304, 121.4737),
            city("广州", "广东", "guangzhou", 23.1291, 113.2644),
            city("深圳", "广东", "shenzhen", 22.5431, 114.0579),
            city("杭州", "浙江", "hangzhou", 30.2741, 120.1551),
            city("成都", "四川", "chengdu", 30.5728, 104.0668),
            city("武汉", "湖北", "wuhan", 30.5928, 114.3055),
            city("重庆", "重庆", "chongqing", 29.5630, 106.5516),
            city("南京", "江苏", "nanjing", 32.0603, 118.7969),
            city("西安", "陕西", "xian", 34.3416, 108.9398),
            city("长沙", "湖南", "changsha", 28.2282, 112.9388),
            city("郑州", "河南", "zhengzhou", 34.7473, 113.6249),
            city("苏州", "江苏", "suzhou", 31.2989, 120.5853),
            city("青岛", "山东", "qingdao", 36.0671, 120.3826),
            city("济南", "山东", "jinan", 36.6512, 117.1201),
            city("天津", "天津", "tianjin", 39.0842, 117.2010),
            city("合肥", "安徽", "hefei", 31.8206, 117.2272),
            city("福州", "福建", "fuzhou", 26.0745, 119.2965),
            city("厦门", "福建", "xiamen", 24.4798, 118.0894),
            city("泉州", "福建", "quanzhou", 24.8741, 118.6757),
            city("南昌", "江西", "nanchang", 28.6829, 115.8579),
            city("南宁", "广西", "nanning", 22.8170, 108.3669),
            city("桂林", "广西", "guilin", 25.2736, 110.2900),
            city("贵阳", "贵州", "guiyang", 26.6470, 106.6302),
            city("昆明", "云南", "kunming", 24.8801, 102.8329),
            city("大理", "云南", "dali", 25.6065, 100.2676),
            city("海口", "海南", "haikou", 20.0440, 110.1983),
            city("三亚", "海南", "sanya", 18.2528, 109.5119),
            city("石家庄", "河北", "shijiazhuang", 38.0428, 114.5149),
            city("太原", "山西", "taiyuan", 37.8706, 112.5489),
            city("沈阳", "辽宁", "shenyang", 41.8057, 123.4315),
            city("大连", "辽宁", "dalian", 38.9140, 121.6147),
            city("长春", "吉林", "changchun", 43.8160, 125.3236),
            city("哈尔滨", "黑龙江", "harbin", 45.8038, 126.5349),
            city("呼和浩特", "内蒙古", "hohhot", 40.8424, 111.7492),
            city("兰州", "甘肃", "lanzhou", 36.0611, 103.8343),
            city("西宁", "青海", "xining", 36.6171, 101.7782),
            city("银川", "宁夏", "yinchuan", 38.4872, 106.2309),
            city("拉萨", "西藏", "lhasa", 29.6520, 91.1721),
            city("乌鲁木齐", "新疆", "urumqi", 43.8256, 87.6168),
            city("珠海", "广东", "zhuhai", 22.2710, 113.5767),
            city("佛山", "广东", "foshan", 23.0218, 113.1214),
            city("东莞", "广东", "dongguan", 23.0207, 113.7518),
            city("汕头", "广东", "shantou", 23.3540, 116.6819),
            city("宁波", "浙江", "ningbo", 29.8683, 121.5440),
            city("温州", "浙江", "wenzhou", 27.9938, 120.6994),
            city("无锡", "江苏", "wuxi", 31.4912, 120.3119),
            city("徐州", "江苏", "xuzhou", 34.2044, 117.2858),
            city("香港", "中国香港", "hong kong hk", 22.3193, 114.1694),
            city("澳门", "中国澳门", "macao macau mo", 22.1987, 113.5439),
            city("台北", "台湾", "taipei", 25.0330, 121.5654),
            city("高雄", "台湾", "kaohsiung", 22.6273, 120.3014),
            city("东京", "日本", "tokyo", 35.6762, 139.6503),
            city("大阪", "日本", "osaka", 34.6937, 135.5023),
            city("札幌", "日本", "sapporo", 43.0618, 141.3545),
            city("首尔", "韩国", "seoul", 37.5665, 126.9780),
            city("新加坡", "新加坡", "singapore", 1.3521, 103.8198),
            city("吉隆坡", "马来西亚", "kuala lumpur", 3.1390, 101.6869),
            city("曼谷", "泰国", "bangkok", 13.7563, 100.5018),
            city("河内", "越南", "hanoi", 21.0278, 105.8342),
            city("悉尼", "澳大利亚", "sydney", -33.8688, 151.2093),
            city("墨尔本", "澳大利亚", "melbourne", -37.8136, 144.9631),
            city("奥克兰", "新西兰", "auckland", -36.8509, 174.7645),
            city("伦敦", "英国", "london", 51.5072, -0.1276),
            city("巴黎", "法国", "paris", 48.8566, 2.3522),
            city("柏林", "德国", "berlin", 52.5200, 13.4050),
            city("罗马", "意大利", "rome", 41.9028, 12.4964),
            city("马德里", "西班牙", "madrid", 40.4168, -3.7038),
            city("纽约", "美国", "new york nyc", 40.7128, -74.0060),
            city("洛杉矶", "美国", "los angeles", 34.0522, -118.2437),
            city("旧金山", "美国", "san francisco", 37.7749, -122.4194),
            city("温哥华", "加拿大", "vancouver", 49.2827, -123.1207),
            city("多伦多", "加拿大", "toronto", 43.6532, -79.3832)
    ));

    private WeatherCities() {}

    private static WeatherStore.City city(String name, String region, String alias, double latitude, double longitude) {
        return new WeatherStore.City(name, region, alias, latitude, longitude);
    }

    static List<WeatherStore.City> filter(String input) {
        String query = input.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return CITIES;
        List<WeatherStore.City> results = new ArrayList<>();
        for (WeatherStore.City city : CITIES) {
            if (city.name.contains(query) || city.region.contains(query) || city.alias.contains(query)) {
                results.add(city);
            }
        }
        return results;
    }
}
