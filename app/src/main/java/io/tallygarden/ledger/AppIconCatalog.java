package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.tallygarden.ledger.FrequentApps.Item;

/** The groups organize the icon picker independently of ledger categories. */
final class AppIconCatalog {
    private static final Map<String, Item> BY_ICON = new LinkedHashMap<>();
    private static final Set<String> GROUP_NAMES = new LinkedHashSet<>();

    static {
        add("AI工具",
                "ChatGPT", "chatgpt", "DeepSeek", "deepseek", "豆包", "doubao", "Claude", "claude",
                "Gemini", "gemini", "千问", "qwen", "元宝", "yuanbao", "Kimi", "kimi", "文心一言", "wenxin",
                "智谱清言", "zhipu", "Grok", "grok", "Perplexity", "perplexity", "Poe", "poe",
                "Midjourney", "midjourney", "Suno", "suno", "Manus", "manus", "MiniMax", "minimax",
                "Mistral", "mistral", "即梦AI", "jimeng", "可灵AI", "kling", "灵光", "lingguang", "腾讯ima", "ima",
                "WorkBuddy", "workbuddy", "Meta AI", "metaai", "Gemini Notebook", "notebooklm",
                "Character.AI", "characterai", "ElevenLabs", "elevenlabs");

        add("开发",
                "GitHub", "github", "Cursor", "cursor", "Vercel", "vercel", "Linear", "linear",
                "Firecrawl", "firecrawl", "CSDN", "csdn", "TestFlight", "testflight",
                "Apple Developer", "appledeveloper", "App Store Connect", "appstoreconnect",
                "Replit", "replit", "Termius", "termius", "Expo Go", "expogo", "Scriptable", "scriptable",
                "iSH", "ish", "Pythonista", "pythonista");

        add("视频",
                "哔哩哔哩", "bilibili", "爱奇艺", "iqiyi", "腾讯视频", "tencentvideo", "优酷", "youku", "芒果TV", "mgtv",
                "抖音", "douyin", "快手", "kuaishou", "猫眼", "maoyan", "咪咕视频", "miguvideo", "虎牙直播", "huya",
                "央视频", "yangshipin", "红果短剧", "hongguo", "TikTok", "tiktok", "Tubi", "tubi",
                "Twitch", "twitch",
                "剪映", "jianying", "Netflix", "netflix", "YouTube", "youtube", "Apple TV", "appletv",
                "Disney+", "disneyplus", "Prime Video", "primevideo", "HBO Max", "hbomax",
                "CapCut", "capcut", "Paramount+", "paramount", "Peacock", "peacock",
                "Crunchyroll", "crunchyroll", "Hulu", "hulu");

        add("音乐",
                "网易云音乐", "neteasemusic", "QQ 音乐", "qqmusic", "酷狗音乐", "kugou", "汽水音乐", "qishui",
                "大麦", "damai", "酷我音乐", "kuwo", "咪咕音乐", "migumusic", "小宇宙", "xiaoyuzhou", "猫耳FM", "maoer",
                "全民K歌", "qmkg", "Shazam", "shazam",
                "Apple Music", "applemusic", "Spotify", "spotify", "YouTube Music", "youtubemusic",
                "SoundCloud", "soundcloud", "Amazon Music", "amazonmusic", "Pandora", "pandora",
                "TIDAL", "tidal");

        add("购物",
                "淘宝", "taobao", "京东", "jd", "拼多多", "pinduoduo", "抖音商城", "douyinmall", "闲鱼", "xianyu",
                "得物", "dewu", "唯品会", "vipshop", "阿里巴巴1688", "alibaba1688", "转转", "zhuanzhuan",
                "微店", "weidian", "优衣库", "uniqlo", "无印良品", "muji", "交易猫", "jiaoyimao", "Amazon", "amazon",
                "eBay", "ebay", "Temu", "temu", "SHEIN", "shein", "Etsy", "etsy", "Best Buy", "bestbuy",
                "AliExpress", "aliexpress",
                "盒马", "hema", "山姆会员超市", "samsclub", "小象超市", "xiaoxiang", "叮咚买菜", "dingdong",
                "永辉超市", "yonghui", "沃尔玛", "walmart", "朴朴超市", "pupu", "大润发优鲜", "rtmarket",
                "顺丰速运", "sfexpress", "七鲜", "qixian", "麦德龙", "metro", "Costco", "costco",
                "Target", "target",
                "App Store", "appstore",
                "支付宝", "alipay", "花呗", "huabei", "京东金融", "jdfinance", "招商银行", "cmb", "工商银行", "icbc",
                "建设银行", "ccb", "农业银行", "abc", "邮政储蓄银行", "psbc", "民生银行", "cmbc", "中国银行", "boc",
                "京东白条", "baitiao", "Google Pay", "googlepay", "Visa", "visa",
                "Mastercard", "mastercard");

        add("游戏",
                "Xbox", "xbox", "PlayStation", "playstation", "任天堂", "nintendo", "王者荣耀", "honorofkings",
                "和平精英", "peaceelite", "蛋仔派对", "eggyparty", "三角洲行动", "deltaforce", "金铲铲之战", "goldenspatula",
                "QQ飞车", "qqspeed", "原神", "genshin", "崩坏：星穹铁道", "starrail", "绝区零", "zenless",
                "无畏契约：源能行动", "valorant", "开心消消乐", "happyelements", "第五人格", "identityv", "TapTap", "taptap",
                "小黑盒", "heybox", "Steam", "steam", "Roblox", "roblox", "Minecraft", "minecraft",
                "Fortnite", "fortnite", "PUBG MOBILE", "pubg", "Pokémon GO", "pokemongo",
                "Clash of Clans", "clashofclans", "Clash Royale", "clashroyale",
                "Brawl Stars", "brawlstars", "Epic Games", "epicgames", "Stardew Valley", "stardewvalley",
                "Balatro", "balatro",
                "Google Play Pass", "googleplaypass");

        add("出行",
                "滴滴出行", "didi", "铁路12306", "railway12306", "高德地图", "amap", "哈啰", "hellobike",
                "百度地图", "baidumap", "货拉拉", "huolala", "智行火车票", "zhixing", "花小猪打车", "huaxiaozhu",
                "Google Maps", "googlemaps", "Uber", "uber", "Lyft", "lyft", "Grab", "grab",
                "Waymo", "waymo",
                "携程旅行", "ctrip", "同程旅行", "tongcheng", "去哪儿旅行", "qunar", "飞猪旅行", "fliggy", "华住会", "huazhu",
                "航旅纵横", "umetrip", "中国国航", "airchina", "南方航空", "chinasouthern", "东方航空", "chinaeastern",
                "Booking.com", "booking", "Airbnb", "airbnb");

        add("美食",
                "美团", "meituan", "饿了么", "eleme", "麦当劳", "mcdonalds", "肯德基", "kfc", "美团外卖", "meituanwaimai",
                "大众点评", "dianping", "海底捞", "haidilao", "必胜客", "pizzahut", "汉堡王", "burgerking",
                "达美乐", "dominos", "抖省省", "doushengsheng", "下厨房", "xiachufang", "京东外卖", "jdwaimai",
                "Uber Eats", "ubereats", "DoorDash", "doordash", "Subway", "subway",
                "Taco Bell", "tacobell", "Chick-fil-A", "chickfila", "Chipotle", "chipotle",
                "Yelp", "yelp",
                "瑞幸咖啡", "luckin", "星巴克", "starbucks", "喜茶", "heytea", "蜜雪冰城", "mixue", "库迪咖啡", "cotti",
                "霸王茶姬", "chagee",
                "7-Eleven", "seveneleven", "Instacart", "instacart");

        add("云与存储",
                "百度网盘", "baidunetdisk", "阿里云盘", "aliyundrive", "夸克", "quark", "iCloud+", "icloud",
                "Google One", "googleone", "OneDrive", "onedrive", "Dropbox", "dropbox", "迅雷", "xunlei",
                "中国移动云盘", "mobilecloud", "Google Drive", "googledrive", "Google Photos", "googlephotos",
                "MEGA", "mega", "Box", "box", "Proton Drive", "protondrive",
                "Synology Drive", "synologydrive");

        add("服务器与代理",
                "阿里云", "aliyun", "腾讯云", "tencentcloud", "Cloudflare", "cloudflare", "Vultr", "vultr",
                "IPRoyal", "iproyal", "UU加速器", "uu", "Proton VPN", "protonvpn",
                "Shadowrocket", "shadowrocket", "Loon", "loon", "Stash", "stash", "NordVPN", "nordvpn",
                "Surfshark", "surfshark", "Tailscale", "tailscale", "AWS Console", "aws",
                "Microsoft Azure", "azure", "Google Cloud", "googlecloud");

        add("通讯",
                "微信", "wechat",
                "QQ", "qq",
                "Telegram", "telegram", "Microsoft Teams", "teams", "Zoom", "zoom", "Slack", "slack",
                "中国移动", "chinamobile", "中国电信", "chinatelecom", "中国联通", "chinaunicom",
                "中国广电", "chinabroadnet", "钉钉", "dingtalk", "飞书", "feishu", "企业微信", "wecom",
                "腾讯会议", "wemeet", "QQ邮箱", "qqmail", "WhatsApp", "whatsapp", "Signal", "signal",
                "Messenger", "messenger", "Google Meet", "googlemeet", "Gmail", "gmail",
                "Outlook", "outlook", "LINE", "line");

        add("社交",
                "小红书", "xiaohongshu",
                "微博", "weibo", "豆瓣", "douban", "百度贴吧", "tieba", "Soul", "soul", "LOFTER", "lofter",
                "陌陌", "momo", "Instagram", "instagram", "Facebook", "facebook", "Threads", "threads",
                "Reddit", "reddit", "Snapchat", "snapchat", "Pinterest", "pinterest",
                "LinkedIn", "linkedin", "Bluesky", "bluesky",
                "X", "x", "Discord", "discord");

        add("效率",
                "WPS", "wps", "Microsoft 365", "microsoft365", "Notion", "notion", "Canva", "canva",
                "Adobe", "adobe", "Figma", "figma", "1Password", "onepassword", "WinRAR", "rar",
                "Raycast", "raycast", "扫描全能王", "camscanner", "倒数日", "daysmatter", "夸克扫描王", "quarkscan",
                "滴答清单", "dida", "Google Docs", "googledocs", "Google Sheets", "googlesheets",
                "Google Calendar", "googlecalendar", "Microsoft Word", "word", "Microsoft Excel", "excel",
                "Microsoft PowerPoint", "powerpoint", "Goodnotes", "goodnotes", "Obsidian", "obsidian",
                "Todoist", "todoist", "Trello", "trello",
                "网上国网", "stategrid");

        add("学习",
                "微信读书", "weread", "得到", "dedao", "知乎", "zhihu", "多邻国", "duolingo", "百词斩", "baicizhan",
                "作业帮", "zuoyebang", "不背单词", "bubei", "粉笔", "fenbi", "学习通", "xuexitong",
                "豆包爱学", "doubaoedu", "Quizlet", "quizlet", "AnkiMobile", "anki", "HelloTalk", "hellotalk",
                "Google Classroom", "googleclassroom", "Khan Academy", "khanacademy",
                "Coursera", "coursera", "Udemy", "udemy", "Kindle", "kindle",
                "番茄小说", "fanqie",
                "Keep", "keep");
    }

    static final List<Item> ALL = Collections.unmodifiableList(new ArrayList<>(BY_ICON.values()));
    static final Set<String> GROUPS = Collections.unmodifiableSet(GROUP_NAMES);
    static final List<Item> DEFAULTS = Collections.unmodifiableList(Arrays.asList(
            BY_ICON.get("taobao"), BY_ICON.get("jd"), BY_ICON.get("pinduoduo"),
            BY_ICON.get("meituan"), BY_ICON.get("eleme"), BY_ICON.get("mcdonalds"),
            BY_ICON.get("kfc"), BY_ICON.get("luckin"), BY_ICON.get("starbucks"),
            BY_ICON.get("heytea"), BY_ICON.get("mixue"), BY_ICON.get("didi"),
            BY_ICON.get("railway12306"), BY_ICON.get("ctrip"), BY_ICON.get("hema"),
            BY_ICON.get("samsclub"), BY_ICON.get("maoyan")));

    static boolean contains(String key) { return BY_ICON.containsKey(key); }

    static String groupOf(String key) {
        Item preset = BY_ICON.get(key);
        return preset == null ? "" : preset.group;
    }

    private static void add(String group, String... pairs) {
        GROUP_NAMES.add(group);
        for (int i = 0; i < pairs.length; i += 2) {
            String key = pairs[i + 1];
            BY_ICON.put(key, new Item(pairs[i], key, group));
        }
    }

    private AppIconCatalog() {}
}
