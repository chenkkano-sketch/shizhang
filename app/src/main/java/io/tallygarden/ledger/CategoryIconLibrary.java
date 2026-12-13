package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Picker groups are independent of the user's category tree. Picture keys survive reordering. */
final class CategoryIconLibrary {
    static final String PICTURE = "pic:";
    private static final Map<String, Icon> ICONS = new LinkedHashMap<>();
    private static final Set<String> SECTIONS = new LinkedHashSet<>();

    static final class Icon {
        final String key, group, name, glyph;
        private final String keywords;

        Icon(String group, String key, String name, String glyph, String aliases) {
            this.group = group;
            this.key = key;
            this.name = name;
            this.glyph = glyph;
            String legacy = key.startsWith(PICTURE) ? "" : key;
            keywords = (group + " " + name + " " + legacy + " " + aliases).toLowerCase(Locale.ROOT);
        }
    }

    // Tabler Icons 3.58.0, regular outline. category_lines.ttf maps just these
    // icons to private-use glyphs. Only the key is saved in the ledger.
    static {
        add("收入", "pic:工资", "工资", "\ue000", "moneybag 月薪 薪资 薪水");
        add("收入", "pic:奖金", "奖金", "\ue001", "cash-star 年终奖 提成");
        add("收入", "pic:兼职", "兼职", "\ue002", "briefcase-2 外快 副业");
        add("收入", "pic:报销", "报销", "\ue003", "receipt-yuan 票据");
        add("收入", "pic:补贴", "补贴", "\ue004", "cash-plus 津贴");
        add("收入", "pic:稿费", "稿费", "\ue005", "writing 稿酬");
        add("收入", "pic:加班", "加班", "\ue006", "clock-plus 加班费");
        add("收入", "pic:提成", "提成", "\ue007", "cash-coin 佣金");
        add("收入", "pic:年终奖", "年终奖", "\ue008", "medal-2 奖金");
        add("收入", "pic:租金", "租金", "\ue009", "key 出租 收租");
        add("收入", "pic:项目", "项目", "\ue00a", "folders 接单");
        add("收入", "pic:二手", "二手", "\ue00b", "recycle 闲置 回收");
        add("收入", "pic:退货", "退货", "\ue00c", "truck-return 退款");
        add("收入", "bills", "钞票", "\ue00d", "cash-banknote 现金");
        add("收入", "award", "奖杯", "\ue00e", "trophy 奖励");
        add("收入", "return", "退款", "\ue00f", "credit-card-refund 退货 返现");

        add("餐饮", "pic:早餐", "早餐", "\ue010", "egg-fried 早饭 早点");
        add("餐饮", "pic:午餐", "午餐", "\ue011", "bowl-spoon 午饭 便当");
        add("餐饮", "pic:晚餐", "晚餐", "\ue012", "cooker 晚饭 火锅");
        add("餐饮", "pic:外卖", "外卖", "\ue013", "paper-bag 打包 快餐");
        add("餐饮", "pic:零食", "零食", "\ue014", "chocolate 膨化 爆米花");
        add("餐饮", "pic:咖啡", "咖啡", "\ue015", "拿铁 美式 coffee");
        add("餐饮", "pic:奶茶", "奶茶", "\ue016", "bubble-tea 珍珠 饮料");
        add("餐饮", "pic:水果", "水果", "\ue017", "apple 苹果");
        add("餐饮", "pic:买菜", "买菜", "\ue018", "salad 蔬菜 生鲜");
        add("餐饮", "pic:面食", "面食", "\ue019", "bowl-chopsticks 拉面 夜宵");
        add("餐饮", "pic:甜点", "甜点", "\ue01a", "cake-roll 下午茶 甜品");
        add("餐饮", "pic:啤酒", "啤酒", "\ue01b", "beer 酒水");
        add("餐饮", "meal", "餐具", "\ue01c", "tools-kitchen-2 吃饭 美食");
        add("餐饮", "coffee", "咖啡杯", "\ue01d", "mug 热饮");
        add("餐饮", "drink", "饮品", "\ue01e", "cup 果汁 饮料");
        add("餐饮", "pizza", "披萨", "\ue01f", "比萨");
        add("餐饮", "burger", "汉堡", "\ue020", "快餐");
        add("餐饮", "bread", "面包", "\ue021", "烘焙");
        add("餐饮", "soup", "汤碗", "\ue022", "热汤");
        add("餐饮", "popsicle", "冰棒", "\ue023", "ice-cream-2 雪糕 冰淇淋");
        add("餐饮", "cake", "蛋糕", "\ue024", "生日");
        add("餐饮", "candy", "糖果", "\ue025", "甜食");
        add("餐饮", "wine", "红酒", "\ue026", "glass-full 葡萄酒");
        add("餐饮", "cookie", "饼干", "\ue027", "曲奇");

        add("宠物", "pic:猫咪", "猫咪", "\ue028", "cat 猫猫 猫砂");
        add("宠物", "pic:狗狗", "狗狗", "\ue029", "dog 小狗");
        add("宠物", "pic:宠粮", "宠粮", "\ue02a", "dog-bowl 罐头 猫粮 狗粮");
        add("宠物", "pic:鱼缸", "鱼缸", "\ue02b", "fish 观赏鱼");
        add("宠物", "pic:兔子", "兔子", "\ue02c", "carrot 小兔");
        add("宠物", "pic:仓鼠", "仓鼠", "\ue02d", "nut 鼠粮");
        add("宠物", "pic:宠物鸟", "宠物鸟", "\ue02e", "egg 鹦鹉");
        add("宠物", "pic:护理", "护理", "\ue02f", "droplet-heart 宠物 洗澡 美容");
        add("宠物", "paw", "爪印", "\ue030", "猫爪 狗爪");

        add("服饰", "pic:服饰", "服饰", "\ue031", "shirt 衣服 上衣 短袖");
        add("服饰", "pic:裙子", "裙子", "\ue032", "hanger 连衣裙 女装");
        add("服饰", "pic:裤子", "裤子", "\ue033", "hanger-2 牛仔裤");
        add("服饰", "pic:外套", "外套", "\ue034", "jacket 大衣");
        add("服饰", "pic:鞋子", "鞋子", "\ue035", "shoe 运动鞋");
        add("服饰", "pic:包包", "包包", "\ue036", "beach-bag 手袋 皮包");
        add("服饰", "pic:帽子", "帽子", "\ue037", "helmet 遮阳");
        add("服饰", "pic:眼镜", "眼镜", "\ue038", "eyeglass 配镜");
        add("服饰", "bag", "购物袋", "\ue039", "shopping-bag 购物");

        add("公司", "pic:办公", "办公", "\ue03a", "building-skyscraper 写字楼 办公室");
        add("公司", "pic:打印", "打印", "\ue03b", "printer 打印机 复印");
        add("公司", "pic:文件", "文件", "\ue03c", "folder 资料 文件夹");
        add("公司", "pic:寄件", "寄件", "\ue03d", "mail 邮件 信封");
        add("公司", "pic:会议", "会议", "\ue03e", "presentation 培训 办公用品");
        add("公司", "pic:出差", "出差", "\ue03f", "luggage 行李箱 差旅");
        add("公司", "case", "公文包", "\ue040", "briefcase 工作 商务");

        add("家庭", "pic:房租", "房租", "\ue041", "home-key 租房 房屋");
        add("家庭", "pic:水电", "水电", "\ue042", "droplet-bolt 水费 水电费");
        add("家庭", "pic:电费", "电费", "\ue043", "bulb 照明 灯泡");
        add("家庭", "pic:燃气", "燃气", "\ue044", "flame 煤气 天然气");
        add("家庭", "pic:网费", "网费", "\ue045", "wifi 网络 宽带");
        add("家庭", "pic:家用", "家用", "\ue046", "home-heart 房贷 物业");
        add("家庭", "pic:家电", "家电", "\ue047", "device-tv 电视机");
        add("家庭", "pic:维修", "维修", "\ue048", "tool 修理 家修");
        add("家庭", "home", "房屋", "\ue049", "住房 居住");

        add("交通", "pic:公交", "公交", "\ue04a", "bus 巴士 公交车");
        add("交通", "pic:地铁", "地铁", "\ue04b", "route 轻轨");
        add("交通", "pic:打车", "打车", "\ue04c", "car-pin 出租车 滴滴 网约车");
        add("交通", "pic:单车", "单车", "\ue04d", "bike 自行车 共享 骑行");
        add("交通", "pic:机票", "机票", "\ue04e", "plane-departure 航班 飞机票");
        add("交通", "pic:高铁", "高铁", "\ue04f", "track 动车 火车票");
        add("交通", "pic:轮船", "轮船", "\ue050", "ship 船票");
        add("交通", "bus", "巴士", "\ue051", "bus-stop 公交车");
        add("交通", "train", "列车", "\ue052", "铁路");
        add("交通", "plane", "飞机", "\ue053", "航空");

        add("理财", "pic:股票", "股票", "\ue054", "chart-candle 炒股 证券");
        add("理财", "pic:利息", "利息", "\ue055", "circle-percentage 收益 利率");
        add("理财", "pic:存款", "存款", "\ue056", "building-bank 储蓄 银行");
        add("理财", "pic:基金", "基金", "\ue057", "chart-pie 投资");
        add("理财", "pic:还款", "还款", "\ue058", "credit-card-pay 信用卡 贷款");
        add("理财", "pic:黄金", "黄金", "\ue059", "coins 金币 贵金属");
        add("理财", "pic:分红", "分红", "\ue05a", "cash-share 分成 股息");
        add("理财", "pic:保险", "保险", "\ue05b", "shield-check 保费");
        add("理财", "trend", "折线", "\ue05c", "trending-up 走势");
        add("理财", "wallet", "钱包", "\ue05d", "现金");

        add("美妆", "pic:口红", "口红", "\ue05e", "highlight 彩妆 唇膏");
        add("美妆", "pic:护肤", "护肤", "\ue05f", "hand-sanitizer 面霜 乳液 防晒");
        add("美妆", "pic:美甲", "美甲", "\ue060", "hand-finger 指甲油");
        add("美妆", "pic:理发", "理发", "\ue061", "scissors 美发 剪发");
        add("美妆", "pic:美容", "美容", "\ue062", "massage 按摩 护理");
        add("美妆", "pic:香水", "香水", "\ue063", "perfume 香氛");
        add("美妆", "pic:化妆镜", "化妆镜", "\ue064", "zoom 镜子");

        add("母婴", "pic:奶粉", "奶粉", "\ue065", "baby-bottle 奶瓶 婴儿");
        add("母婴", "pic:宝宝", "宝宝", "\ue066", "mood-kid 尿布 纸尿裤");
        add("母婴", "pic:玩具", "玩具", "\ue067", "horse-toy 玩偶 小熊");
        add("母婴", "pic:辅食", "辅食", "\ue068", "bowl 米糊");
        add("母婴", "pic:孕检", "孕检", "\ue069", "baby-carriage 怀孕 产检");
        add("母婴", "pic:积木", "积木", "\ue06a", "puzzle 早教 拼图");
        add("母婴", "pic:童装", "童装", "\ue06b", "shirt-sport 儿童");

        add("其他", "pic:收藏", "收藏", "\ue06c", "star 星星");
        add("其他", "pic:临时", "临时", "\ue06d", "pinned 图钉");
        add("其他", "pic:待定", "待定", "\ue06e", "help 问号");
        add("其他", "pic:心愿", "心愿", "\ue06f", "sparkles 闪光");
        add("其他", "pic:纪念", "纪念", "\ue070", "ribbon-health 丝带");
        add("其他", "tag", "标签", "\ue071", "标记");
        add("其他", "other", "更多", "\ue072", "dots-circle-horizontal 杂项");

        add("汽车", "pic:购车", "购车", "\ue073", "car-suv 买车 轿车");
        add("汽车", "pic:加油", "加油", "\ue074", "gas-station 汽油 油费");
        add("汽车", "pic:停车", "停车", "\ue075", "parking 车位 停车费");
        add("汽车", "pic:充电", "充电", "\ue076", "charging-pile 新能源 电池");
        add("汽车", "pic:保养", "保养", "\ue077", "car-lifter 修车 维修");
        add("汽车", "pic:过路", "过路", "\ue078", "road 高速 过路费 通行费");
        add("汽车", "pic:洗车", "洗车", "\ue079", "wiper-wash 清洗");
        add("汽车", "car", "轿车", "\ue07a", "私家车");
        add("汽车", "fuel", "加油站", "\ue07b", "gas-station-pin 燃油");

        add("人情", "pic:红包", "红包", "\ue07c", "mail-heart 压岁钱 礼金");
        add("人情", "pic:礼物", "礼物", "\ue07d", "gift-open 送礼 礼品");
        add("人情", "pic:婚礼", "婚礼", "\ue07e", "building-church 结婚 份子钱 随礼");
        add("人情", "pic:生日", "生日", "\ue07f", "balloon 庆生");
        add("人情", "pic:聚餐", "聚餐", "\ue080", "glass-champagne 聚会 请客");
        add("人情", "pic:礼金", "礼金", "\ue081", "cash-heart 随礼 份子钱");
        add("人情", "pic:孝敬", "孝敬", "\ue082", "old 长辈 孝亲 父母");
        add("人情", "gift", "礼盒", "\ue083", "礼品");

        add("日常", "pic:日用", "日用", "\ue084", "shopping-cart 超市 购物 生活用品");
        add("日常", "pic:纸巾", "纸巾", "\ue085", "toilet-paper 卷纸");
        add("日常", "pic:清洁", "清洁", "\ue086", "spray 扫除 家政");
        add("日常", "pic:洗护", "洗护", "\ue087", "wash-machine 肥皂 洗衣");
        add("日常", "pic:牙刷", "牙刷", "\ue088", "dental 口腔 洗漱");
        add("日常", "pic:快递", "快递", "\ue089", "package 包裹 邮费 运费");
        add("日常", "pic:超市", "超市", "\ue08a", "building-store 便利店 商店");
        add("日常", "pic:网购", "网购", "\ue08b", "shopping-cart-check 电商 购物");
        add("日常", "basket", "菜篮", "\ue08c", "采购");

        add("生活", "pic:话费", "话费", "\ue08d", "phone 电话 通讯 通信");
        add("生活", "pic:酒店", "酒店", "\ue08e", "hotel-service 住宿 民宿");
        add("生活", "pic:旅行", "旅行", "\ue08f", "beach 旅游 度假");
        add("生活", "pic:闹钟", "闹钟", "\ue090", "alarm 提醒");
        add("生活", "pic:住宿", "住宿", "\ue091", "tent 露营 民宿");
        add("生活", "pic:景点", "景点", "\ue092", "mountain 门票 旅游");
        add("生活", "pic:会员", "会员", "\ue093", "crown 订阅 VIP");
        add("生活", "pic:洗澡", "洗澡", "\ue094", "bath 沐浴");
        add("生活", "pic:雨伞", "雨伞", "\ue095", "umbrella 下雨");
        add("生活", "calendar", "日历", "\ue096", "订阅 会员 日期");

        add("数码", "pic:手机", "手机", "\ue097", "device-mobile 通讯 智能机");
        add("数码", "pic:电脑", "电脑", "\ue098", "device-laptop 笔记本 PC");
        add("数码", "pic:耳机", "耳机", "\ue099", "headphones 蓝牙");
        add("数码", "pic:键盘", "键盘", "\ue09a", "keyboard 外设");
        add("数码", "pic:鼠标", "鼠标", "\ue09b", "mouse 配件");
        add("数码", "pic:手表", "手表", "\ue09c", "device-watch 智能手表");
        add("数码", "pic:存储", "存储", "\ue09d", "device-sd-card 硬盘");
        add("数码", "pic:显示器", "显示器", "\ue09e", "device-desktop 屏幕");
        add("数码", "phone", "移动电话", "\ue09f", "device-mobile-vibration 通信");

        add("校园", "pic:书籍", "书籍", "\ue0a0", "books 图书 教材 课本");
        add("校园", "pic:文具", "文具", "\ue0a1", "pencil 铅笔 文具店");
        add("校园", "pic:网课", "网课", "\ue0a2", "chalkboard-teacher 在线课程");
        add("校园", "pic:考试", "考试", "\ue0a3", "file-pencil 报名费 考试费");
        add("校园", "pic:学费", "学费", "\ue0a4", "building-community 学校 教育");
        add("校园", "pic:书包", "书包", "\ue0a5", "backpack 背包");
        add("校园", "pic:毕业", "毕业", "\ue0a6", "school 学位");
        add("校园", "study", "学习", "\ue0a7", "book-2 教育 培训");

        add("兴趣", "pic:摄影", "摄影", "\ue0a8", "camera 相机 拍照");
        add("兴趣", "pic:绘画", "绘画", "\ue0a9", "palette 美术 画画");
        add("兴趣", "pic:吉他", "吉他", "\ue0aa", "guitar-pick 乐器");
        add("兴趣", "pic:钢琴", "钢琴", "\ue0ab", "piano 音乐 练琴");
        add("兴趣", "pic:阅读", "阅读", "\ue0ac", "book 看书 读书");
        add("兴趣", "pic:手工", "手工", "\ue0ad", "needle-thread 毛线 编织");
        add("兴趣", "pic:钓鱼", "钓鱼", "\ue0ae", "fish-hook 渔具");

        add("医疗", "pic:买药", "买药", "\ue0af", "pill 药品 药店");
        add("医疗", "pic:门诊", "门诊", "\ue0b0", "building-hospital 医院 看病 挂号");
        add("医疗", "pic:体检", "体检", "\ue0b1", "stethoscope 检查 听诊器");
        add("医疗", "pic:疫苗", "疫苗", "\ue0b2", "vaccine 注射 打针");
        add("医疗", "pic:牙科", "牙科", "\ue0b3", "dental-broken 看牙 牙医");
        add("医疗", "pic:防护", "防护", "\ue0b4", "face-mask 口罩");
        add("医疗", "health", "医药箱", "\ue0b5", "first-aid-kit 健康 急救");

        add("娱乐", "pic:电影", "电影", "\ue0b6", "movie 影院");
        add("娱乐", "pic:游戏", "游戏", "\ue0b7", "device-gamepad-2 主机 手柄");
        add("娱乐", "pic:唱歌", "唱歌", "\ue0b8", "microphone 卡拉OK KTV");
        add("娱乐", "pic:音乐", "音乐", "\ue0b9", "music 歌曲");
        add("娱乐", "pic:演出", "演出", "\ue0ba", "ticket 门票 演唱会");
        add("娱乐", "pic:桌游", "桌游", "\ue0bb", "dice 骰子");
        add("娱乐", "pic:游乐园", "游乐园", "\ue0bc", "building-carousel 摩天轮");
        add("娱乐", "pic:戏剧", "戏剧", "\ue0bd", "masks-theater 剧场");
        add("娱乐", "game", "手柄", "\ue0be", "device-gamepad 电竞");

        add("园艺", "pic:绿植", "绿植", "\ue0bf", "plant 盆栽");
        add("园艺", "pic:花卉", "花卉", "\ue0c0", "flower 鲜花 郁金香");
        add("园艺", "pic:种子", "种子", "\ue0c1", "seeding 育苗");
        add("园艺", "pic:仙人掌", "仙人掌", "\ue0c2", "cactus 多肉");
        add("园艺", "pic:树木", "树木", "\ue0c3", "tree 苗木");
        add("园艺", "pic:向日葵", "向日葵", "\ue0c4", "sun-high 鲜花");
        add("园艺", "pic:工具", "工具", "\ue0c5", "shovel 手套");

        add("运动", "pic:运动", "运动", "\ue0c6", "medal 比赛 奖牌");
        add("运动", "pic:跑步", "跑步", "\ue0c7", "run 马拉松");
        add("运动", "pic:健身", "健身", "\ue0c8", "barbell 举重 健身房");
        add("运动", "pic:篮球", "篮球", "\ue0c9", "ball-basketball 球场");
        add("运动", "pic:足球", "足球", "\ue0ca", "ball-football 球赛");
        add("运动", "pic:羽毛球", "羽毛球", "\ue0cb", "feather 球拍");
        add("运动", "pic:游泳", "游泳", "\ue0cc", "swimming 泳池");
        add("运动", "pic:网球", "网球", "\ue0cd", "ball-tennis 球拍");
        add("运动", "pic:乒乓球", "乒乓球", "\ue0ce", "ping-pong 球拍");
        add("运动", "pic:滑雪", "滑雪", "\ue0cf", "ski-jumping 滑板");
        add("运动", "pic:瑜伽", "瑜伽", "\ue0d0", "yoga 冥想");

        add("装修", "pic:装修", "装修", "\ue0d1", "tools 施工 修理");
        add("装修", "pic:家具", "家具", "\ue0d2", "sofa 沙发 家居");
        add("装修", "pic:油漆", "油漆", "\ue0d3", "paint 刷墙 涂料");
        add("装修", "pic:建材", "建材", "\ue0d4", "wall 砖块 瓷砖");
        add("装修", "pic:木工", "木工", "\ue0d5", "hammer 锤子");
        add("装修", "pic:灯具", "灯具", "\ue0d6", "lamp 灯饰");
        add("装修", "pic:床品", "床品", "\ue0d7", "bed 床上用品");
        add("装修", "pic:门窗", "门窗", "\ue0d8", "door 房门");
    }

    private static void add(String group, String key, String name, String glyph, String aliases) {
        SECTIONS.add(group);
        Icon icon = new Icon(group, key, name, glyph, aliases);
        if (ICONS.put(key, icon) != null) throw new IllegalStateException("重复的分类图标 " + key);
    }

    static final Set<String> GROUPS = Collections.unmodifiableSet(SECTIONS);

    static Icon find(String key) {
        return ICONS.get(key);
    }

    static List<Icon> search(String group, String query) {
        String term = query.trim().toLowerCase(Locale.ROOT);
        List<Icon> result = new ArrayList<>();
        for (Icon icon : ICONS.values()) {
            if (!group.isEmpty() && !group.equals(icon.group)) continue;
            if (icon.name.equalsIgnoreCase(term)) result.add(0, icon);
            else if (icon.keywords.contains(term)) result.add(icon);
        }
        return result;
    }

    private CategoryIconLibrary() {}
}
