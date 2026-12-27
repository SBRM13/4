package net.gta5phone;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;

/**
 * Full Benefactor-Panto customization state matching every NBT tag extracted from
 * Benefactor-Panto-3.5.0-mc1.21.1.jar (pico.Pico / pico.Garage / pico.Horns).
 */
public record FullCarTuning(
        int primaryColor,    // 0..63 (PantoPaint slot 0, offset +17)
        int secondaryColor,  // 0..63 (PantoPaint slot 1, offset +17)
        int emblemId,        // 0..15 (PantoEmblem)
        int rimModel,        // 0..24 (PantoRims)
        int rimColor,        // 0..63 (PantoRims / PantoPaint)
        int tires,           // 0..6  (PantoTires)
        int spoiler,         // 0..8  (PantoKit)
        int frontBumper,     // 0..4  (PantoKit)
        int rearBumper,      // 0..4  (PantoKit)
        int skirts,          // 0..3  (PantoKit)
        int tint,            // 0..4  (PantoTrim)
        int horn,            // 0..5  (PantoHorn)
        int engine,          // 0..4  (PantoUpgrades)
        int brakes,          // 0..4  (PantoUpgrades)
        int transmission,    // 0..4  (PantoUpgrades)
        int turbo,           // 0..1  (PantoUpgrades)
        int suspension,      // 0..4  (PantoTrim)
        int nitro,           // 0..1  (PantoTrim)
        int drag,            // 0..1  (PantoTrim)
        String plateText,    // max 8 chars (PantoText)
        int plateBgColor,    // 0..63
        int plateTextColor   // 0..63
) {
    public static final FullCarTuning DEFAULT = new FullCarTuning(
            10, 7, 0,
            0, 7, 0,
            0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0,
            "PANTO", 7, 0
    );

    public static final String[] EMBLEM_NAMES = new String[]{
            "Без эмблемы", "Смартики", "I <3 VICE CITY", "Дебил",
            "Polixez", "Аура", "8", "Завалите ему",
            "Чипо", "Настоящий босс", "Херобрин", "Шина сделал завоз",
            "RESPECTOS", "Дребе", "Снеговик", "Ход гения"
    };

    public static final String[] HORN_NAMES = new String[]{
            "Обычный", "Bark Fart", "Босс", "mazelov tag", "Грузовик", "Буререро щет"
    };

    public static final String[] TIRE_NAMES = new String[]{
            "Стандартные", "Белый контур", "ATOMIC — белый", "FUKARU — белый",
            "ATOMIC — жёлтый", "FUKARU — красный", "ШИНИЧОК — белый"
    };

    public static final String[] RIM_NAMES = new String[]{
            "Заводской", "Октагон", "Доллар", "Пять лучей", "Двойные спицы",
            "Турбина", "Звезда", "Соты", "Моноблок", "Триада",
            "Сетка", "Орбита", "Вилка", "Крест", "Вихрь",
            "Корона", "Стрела", "Паук", "Штурвал", "Веер",
            "Пульс", "Ротор", "Лотос", "Трек", "Солнце"
    };

    public static final String[] SPOILER_NAMES = new String[]{
            "Заводской", "Козырёк", "Козырёк • Цвет 2", "Раздельное крыло",
            "Раздельное крыло • Цвет 2", "Крыло GT", "Крыло GT • Цвет 2",
            "Двухъярусный", "Двухъярусный • Цвет 2"
    };

    public static final String[] FRONT_BUMPER_NAMES = new String[]{
            "Заводской", "Губа", "Клыки", "Сплиттер", "Ралли"
    };

    public static final String[] REAR_BUMPER_NAMES = new String[]{
            "Заводской", "Юбка", "Диффузор", "Рёбра", "Защита"
    };

    public static final String[] SKIRT_NAMES = new String[]{
            "Заводской", "Линия", "Клин", "Ступень"
    };

    public static final String[] TINT_NAMES = new String[]{
            "Без тонировки", "Лёгкая", "Средняя", "Тёмная", "Лимузин"
    };

    public FullCarTuning normalized() {
        String safePlate = (plateText == null || plateText.isBlank()) ? "PANTO" : plateText.trim();
        if (safePlate.length() > 8) {
            safePlate = safePlate.substring(0, 8);
        }
        return new FullCarTuning(
                Math.floorMod(primaryColor, RaceTrackManager.CAR_COLORS.length),
                Math.floorMod(secondaryColor, RaceTrackManager.CAR_COLORS.length),
                Math.max(0, Math.min(EMBLEM_NAMES.length - 1, emblemId)),
                Math.max(0, Math.min(RIM_NAMES.length - 1, rimModel)),
                Math.floorMod(rimColor, RaceTrackManager.CAR_COLORS.length),
                Math.max(0, Math.min(TIRE_NAMES.length - 1, tires)),
                Math.max(0, Math.min(SPOILER_NAMES.length - 1, spoiler)),
                Math.max(0, Math.min(FRONT_BUMPER_NAMES.length - 1, frontBumper)),
                Math.max(0, Math.min(REAR_BUMPER_NAMES.length - 1, rearBumper)),
                Math.max(0, Math.min(SKIRT_NAMES.length - 1, skirts)),
                Math.max(0, Math.min(TINT_NAMES.length - 1, tint)),
                Math.max(0, Math.min(HORN_NAMES.length - 1, horn)),
                Math.max(0, Math.min(4, engine)),
                Math.max(0, Math.min(4, brakes)),
                Math.max(0, Math.min(4, transmission)),
                Math.max(0, Math.min(1, turbo)),
                Math.max(0, Math.min(4, suspension)),
                Math.max(0, Math.min(1, nitro)),
                Math.max(0, Math.min(1, drag)),
                safePlate,
                Math.floorMod(plateBgColor, RaceTrackManager.CAR_COLORS.length),
                Math.floorMod(plateTextColor, RaceTrackManager.CAR_COLORS.length)
        );
    }

    public RaceTrackManager.CarConfig toBaseConfig() {
        return new RaceTrackManager.CarConfig(primaryColor, secondaryColor, emblemId).normalized();
    }

    public int packKit() {
        return (spoiler & 0xF)
                | ((frontBumper & 0xF) << 4)
                | ((rearBumper & 0xF) << 8)
                | ((skirts & 0xF) << 12);
    }

    public int packRims() {
        return (rimModel & 0x3F) | ((rimColor & 0x3F) << 6);
    }

    public int packTrim() {
        return (tint & 0x7)
                | ((suspension & 0x7) << 3)
                | ((nitro & 0x1) << 6)
                | ((drag & 0x1) << 7);
    }

    public int packUpgrades() {
        return (engine & 0x7)
                | ((brakes & 0x7) << 3)
                | ((transmission & 0x7) << 6)
                | ((turbo & 0x1) << 9);
    }

    public void writeNbt(NbtCompound nbt) {
        nbt.putInt("Primary", primaryColor);
        nbt.putInt("Secondary", secondaryColor);
        nbt.putInt("Emblem", emblemId);
        nbt.putInt("RimModel", rimModel);
        nbt.putInt("RimColor", rimColor);
        nbt.putInt("Tires", tires);
        nbt.putInt("Spoiler", spoiler);
        nbt.putInt("FrontBumper", frontBumper);
        nbt.putInt("RearBumper", rearBumper);
        nbt.putInt("Skirts", skirts);
        nbt.putInt("Tint", tint);
        nbt.putInt("Horn", horn);
        nbt.putInt("Engine", engine);
        nbt.putInt("Brakes", brakes);
        nbt.putInt("Transmission", transmission);
        nbt.putInt("Turbo", turbo);
        nbt.putInt("Suspension", suspension);
        nbt.putInt("Nitro", nitro);
        nbt.putInt("Drag", drag);
        nbt.putString("PlateText", plateText != null ? plateText : "PANTO");
        nbt.putInt("PlateBg", plateBgColor);
        nbt.putInt("PlateFg", plateTextColor);
    }

    public static FullCarTuning readNbt(NbtCompound c) {
        return new FullCarTuning(
                c.getInt("Primary"),
                c.getInt("Secondary"),
                c.getInt("Emblem"),
                c.getInt("RimModel"),
                c.contains("RimColor") ? c.getInt("RimColor") : 7,
                c.getInt("Tires"),
                c.getInt("Spoiler"),
                c.getInt("FrontBumper"),
                c.getInt("RearBumper"),
                c.getInt("Skirts"),
                c.getInt("Tint"),
                c.getInt("Horn"),
                c.getInt("Engine"),
                c.getInt("Brakes"),
                c.getInt("Transmission"),
                c.getInt("Turbo"),
                c.getInt("Suspension"),
                c.getInt("Nitro"),
                c.getInt("Drag"),
                c.contains("PlateText") ? c.getString("PlateText") : "PANTO",
                c.contains("PlateBg") ? c.getInt("PlateBg") : 7,
                c.getInt("PlateFg")
        ).normalized();
    }

    public void writeBuf(RegistryByteBuf buf) {
        buf.writeVarInt(primaryColor);
        buf.writeVarInt(secondaryColor);
        buf.writeVarInt(emblemId);
        buf.writeVarInt(rimModel);
        buf.writeVarInt(rimColor);
        buf.writeVarInt(tires);
        buf.writeVarInt(spoiler);
        buf.writeVarInt(frontBumper);
        buf.writeVarInt(rearBumper);
        buf.writeVarInt(skirts);
        buf.writeVarInt(tint);
        buf.writeVarInt(horn);
        buf.writeVarInt(engine);
        buf.writeVarInt(brakes);
        buf.writeVarInt(transmission);
        buf.writeVarInt(turbo);
        buf.writeVarInt(suspension);
        buf.writeVarInt(nitro);
        buf.writeVarInt(drag);
        buf.writeString(plateText != null ? plateText : "PANTO", 16);
        buf.writeVarInt(plateBgColor);
        buf.writeVarInt(plateTextColor);
    }

    public static FullCarTuning readBuf(RegistryByteBuf buf) {
        return new FullCarTuning(
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readString(16), buf.readVarInt(), buf.readVarInt()
        ).normalized();
    }
}
