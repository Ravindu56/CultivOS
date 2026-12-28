"""Text for reason and advice codes. Never remove a code, because saved results refer to it.

The Sinhala and Tamil texts are drafts and need a native reviewer.
"""

LANGUAGES = ("en", "si", "ta")

TEXTS = {
    "SUITS_PADDY_LAND": {
        "en": "Suits paddy land",
        "si": "කුඹුරු ඉඩම්වලට සුදුසුයි",
        "ta": "நெல் வயலுக்கு ஏற்றது",
    },
    "SUITS_HIGHLAND": {
        "en": "Suits highland",
        "si": "ගොඩ ඉඩම්වලට සුදුසුයි",
        "ta": "மேட்டு நிலத்திற்கு ஏற்றது",
    },
    "SUITS_WET": {
        "en": "Suits the wet zone",
        "si": "තෙත් කලාපයට සුදුසුයි",
        "ta": "ஈர வலயத்திற்கு ஏற்றது",
    },
    "SUITS_INTERMEDIATE": {
        "en": "Suits the intermediate zone",
        "si": "අතරමැදි කලාපයට සුදුසුයි",
        "ta": "இடைநிலை வலயத்திற்கு ஏற்றது",
    },
    "SUITS_DRY": {
        "en": "Suits the dry zone",
        "si": "වියළි කලාපයට සුදුසුයි",
        "ta": "உலர் வலயத்திற்கு ஏற்றது",
    },
    "SUITS_MAHA": {
        "en": "Suits the Maha season",
        "si": "මහ කන්නයට සුදුසුයි",
        "ta": "பெரும்போகத்திற்கு ஏற்றது",
    },
    "SUITS_YALA": {
        "en": "Suits the Yala season",
        "si": "යල කන්නයට සුදුසුයි",
        "ta": "சிறுபோகத்திற்கு ஏற்றது",
    },
    "SUITS_RAIN": {
        "en": "Can grow with rain only",
        "si": "වැසි ජලයෙන් පමණක් වගා කළ හැකියි",
        "ta": "மழை நீரில் மட்டும் பயிரிடலாம்",
    },
    "SUITS_MAJOR_SCHEME": {
        "en": "Suits water from a major scheme",
        "si": "මහා වාරි ජලයට සුදුසුයි",
        "ta": "பெரிய நீர்ப்பாசனத் திட்ட நீருக்கு ஏற்றது",
    },
    "SUITS_TANK_OR_ANICUT": {
        "en": "Suits water from a village tank or anicut",
        "si": "ගම් වැවේ හෝ අමුණේ ජලයට සුදුසුයි",
        "ta": "கிராமக் குளம் அல்லது அணைக்கட்டு நீருக்கு ஏற்றது",
    },
    "SUITS_WELL_OR_PUMP": {
        "en": "Suits water from a well or pump",
        "si": "ළිං හෝ පොම්ප ජලයට සුදුසුයි",
        "ta": "கிணறு அல்லது பம்பு நீருக்கு ஏற்றது",
    },
    "PH_IN_RANGE": {
        "en": "The soil pH suits this crop",
        "si": "පසේ pH අගය මෙම බෝගයට සුදුසුයි",
        "ta": "மண்ணின் pH அளவு இப்பயிருக்கு ஏற்றது",
    },
    "PH_OUT_OF_RANGE": {
        "en": "The soil pH does not suit this crop well",
        "si": "පසේ pH අගය මෙම බෝගයට එතරම් සුදුසු නැත",
        "ta": "மண்ணின் pH அளவு இப்பயிருக்கு அவ்வளவாகப் பொருந்தாது",
    },
    "PH_UNKNOWN": {
        "en": "No soil pH was entered",
        "si": "පසේ pH අගය ඇතුළත් කර නැත",
        "ta": "மண்ணின் pH அளவு உள்ளிடப்படவில்லை",
    },
    "PH_RULE_MISSING": {
        "en": "No confirmed pH range for this crop yet",
        "si": "මෙම බෝගයට තහවුරු කළ pH පරාසයක් තවම නැත",
        "ta": "இப்பயிருக்கு உறுதிசெய்யப்பட்ட pH வரம்பு இன்னும் இல்லை",
    },
    "ROTATION_GOOD": {
        "en": "No rotation problem with recent crops",
        "si": "මෑතදී වගා කළ බෝග සමඟ ගැටලුවක් නැත",
        "ta": "அண்மையில் பயிரிட்டவற்றால் சிக்கல் இல்லை",
    },
    "ROTATION_REPEATS": {
        "en": "Not advised straight after the crops grown recently",
        "si": "මෑතදී වගා කළ බෝගවලට පසුව මෙය වගා කිරීම නිර්දේශ නොකෙරේ",
        "ta": "அண்மையில் பயிரிட்டவற்றுக்குப் பின் இதைப் பயிரிடுவது பரிந்துரைக்கப்படவில்லை",
    },
    "ROTATION_NOT_CHECKED": {
        "en": "Rotation was not checked, because recent crops are missing",
        "si": "මෑත වගා තොරතුරු නැති නිසා බෝග මාරුව පරීක්ෂා කළේ නැත",
        "ta": "அண்மைய பயிர் விவரங்கள் இல்லாததால் பயிர்ச் சுழற்சி சரிபார்க்கப்படவில்லை",
    },
    "LOW_NITROGEN": {
        "en": "Soil nitrogen is low. Ask your agrarian service centre",
        "si": "පසේ නයිට්‍රජන් අඩුයි. ගොවිජන සේවා මධ්‍යස්ථානයෙන් විමසන්න",
        "ta": "மண்ணில் நைதரசன் குறைவு. கமநல சேவை நிலையத்தில் கேளுங்கள்",
    },
    "LOW_PHOSPHORUS": {
        "en": "Soil phosphorus is low. Ask your agrarian service centre",
        "si": "පසේ පොස්පරස් අඩුයි. ගොවිජන සේවා මධ්‍යස්ථානයෙන් විමසන්න",
        "ta": "மண்ணில் பொசுபரசு குறைவு. கமநல சேவை நிலையத்தில் கேளுங்கள்",
    },
    "LOW_POTASSIUM": {
        "en": "Soil potassium is low. Ask your agrarian service centre",
        "si": "පසේ පොටෑසියම් අඩුයි. ගොවිජන සේවා මධ්‍යස්ථානයෙන් විමසන්න",
        "ta": "மண்ணில் பொட்டாசியம் குறைவு. கமநல சேவை நிலையத்தில் கேளுங்கள்",
    },
}


def message(code: str, language: str) -> dict[str, str]:
    return {"code": code, "text": TEXTS[code][language]}


def choose_language(accept_language: str | None) -> str:
    """The best supported language in an Accept-Language header, or English."""
    choices = []
    for position, part in enumerate((accept_language or "").split(",")):
        tag, _, weight = part.partition(";q=")
        try:
            quality = float(weight) if weight else 1.0
        except ValueError:
            continue
        language = tag.strip().lower().split("-")[0]
        if language in LANGUAGES and quality > 0:
            choices.append((-quality, position, language))
    return min(choices)[2] if choices else "en"
