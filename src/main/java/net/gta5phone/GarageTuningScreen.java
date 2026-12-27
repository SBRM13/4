package net.gta5phone;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * Full 1-to-1 Los Santos Customs tuning menu reproducing all categories and exact Russian labels
 * extracted from Benefactor-Panto-3.5.0-mc1.21.1.jar (pico.Garage / pico.Horns):
 * - ОКРАСКА (Цвет 1, Цвет 2 — 64 colors each)
 * - Эмблема (16 emblems)
 * - Колёса (Модель дисков 25, Цвет дисков 64, Шины 7)
 * - Обвес (Спойлер 9, Передний 5, Задний 5, Пороги 4, Тонировка 5)
 * - Характеристики (Двигатель 0..4, Тормоза 0..4, Трансмиссия 0..4, Турбонаддув, Подвеска, Нитро, Драг)
 * - Гудки (6 exact horns)
 * - Номер (Текст номера, Цвет фона, Цвет текста)
 * Plus a prominent "Сохранить" button that persists to server PersistentState and triggers smooth drive-out.
 * Arrow keys (Left/Right) and compact bottom buttons smoothly cycle 7 interior camera presets.
 */
public class GarageTuningScreen extends Screen {
    private static final int HEADER_BG = 0xEE1D202E;
    private static final int PANEL_BG = 0xE61E1F30;
    private static final int ROW_BG = 0xCC161926;
    private static final int ROW_SELECTED = 0xAA614114;
    private static final int ACCENT = 0xFFFFBB53;
    private static final int ACCENT_BRIGHT = 0xFFFFD07B;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_MUTED = 0xFFCBD5E1;

    private enum Category {
        MAIN("BENEFACTOR / PANTO"),
        PAINT("ОКРАСКА"),
        EMBLEM("Эмблема"),
        WHEELS("Колёса"),
        BODY("Обвес"),
        PERF("Характеристики"),
        HORN("Гудки"),
        PLATE("Номер");

        final String title;
        Category(String title) { this.title = title; }
    }

    private Category category = Category.MAIN;
    private int selectedRow = 0;
    private boolean actionSent = false;
    private int camPrevX, camPrevY, camPrevW, camPrevH;
    private int camNextX, camNextY, camNextW, camNextH;
    private boolean editingPlate = false;

    // Draft tuning fields
    private int primary, secondary, emblem;
    private int rimModel, rimColor, tires;
    private int spoiler, frontBumper, rearBumper, skirts, tint, horn;
    private int engine, brakes, transmission, turbo, suspension, nitro, drag;
    private String plateText;
    private int plateBg, plateFg;

    // Cached layout hitboxes
    private int panelX, panelY, panelW;
    private int listStartY;
    private int rowH = 18;
    private int backX, backY, backW, backH;
    private int saveX, saveY, saveW, saveH;
    private int arrowW = 16;

    public GarageTuningScreen(FullCarTuning initial) {
        super(Text.literal("Los Santos Customs"));
        FullCarTuning t = (initial != null ? initial : FullCarTuning.DEFAULT).normalized();
        this.primary = t.primaryColor();
        this.secondary = t.secondaryColor();
        this.emblem = t.emblemId();
        this.rimModel = t.rimModel();
        this.rimColor = t.rimColor();
        this.tires = t.tires();
        this.spoiler = t.spoiler();
        this.frontBumper = t.frontBumper();
        this.rearBumper = t.rearBumper();
        this.skirts = t.skirts();
        this.tint = t.tint();
        this.horn = t.horn();
        this.engine = t.engine();
        this.brakes = t.brakes();
        this.transmission = t.transmission();
        this.turbo = t.turbo();
        this.suspension = t.suspension();
        this.nitro = t.nitro();
        this.drag = t.drag();
        this.plateText = t.plateText();
        this.plateBg = t.plateBgColor();
        this.plateFg = t.plateTextColor();
    }

    private FullCarTuning buildTuning() {
        return new FullCarTuning(
                primary, secondary, emblem,
                rimModel, rimColor, tires,
                spoiler, frontBumper, rearBumper, skirts, tint, horn,
                engine, brakes, transmission, turbo, suspension, nitro, drag,
                plateText, plateBg, plateFg
        ).normalized();
    }

    private int rowCount() {
        return switch (category) {
            case MAIN -> 7;
            case PAINT -> 2;
            case EMBLEM -> 1;
            case WHEELS -> 3;
            case BODY -> 5;
            case PERF -> 7;
            case HORN -> 1;
            case PLATE -> 3;
        };
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Keep the live 3D garage and car completely clear
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        MinecraftClient client = this.client != null ? this.client : MinecraftClient.getInstance();
        if (client == null || client.textRenderer == null) {
            return;
        }

        panelW = Math.min(204, Math.max(174, this.width / 3));
        panelX = 12;
        panelY = 14;
        int headerH = 22;
        listStartY = panelY + headerH + 6;
        int rows = rowCount();
        int listH = rows * (rowH + 3) + 2;

        saveW = panelW - 14;
        saveH = 20;
        saveX = panelX + 7;
        saveY = listStartY + listH + 6;

        int hintH = 14;
        int panelH = (saveY + saveH + hintH + 6) - panelY;

        // Shadow & main card
        context.fill(panelX + 2, panelY + 3, panelX + panelW + 2, panelY + panelH + 3, 0x66000000);
        context.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);

        // Header bar
        context.fill(panelX, panelY, panelX + panelW, panelY + headerH, HEADER_BG);
        context.fill(panelX, panelY + headerH - 2, panelX + panelW, panelY + headerH, ACCENT);

        if (category != Category.MAIN) {
            backX = panelX + 5;
            backY = panelY + 4;
            backW = 34;
            backH = 12;
            boolean hovBack = isInside(mouseX, mouseY, backX, backY, backW, backH);
            context.fill(backX, backY, backX + backW, backY + backH, hovBack ? 0x66FFBB53 : 0x33FFBB53);
            drawCentered(context, "‹ Назад", backX + backW / 2.0f, backY + 3.0f, 0.54f, ACCENT_BRIGHT, false);
            PhoneRenderer.drawFittedLeftText(context, this.textRenderer, category.title,
                    backX + backW + 5, panelY + 6.5f, panelW - backW - 16, 0.68f, TEXT_WHITE, true);
        } else {
            backW = 0;
            PhoneRenderer.drawFittedLeftText(context, this.textRenderer, "BENEFACTOR  /  PANTO",
                    panelX + 8, panelY + 6.5f, panelW - 16, 0.68f, ACCENT_BRIGHT, true);
        }

        // Rows
        for (int i = 0; i < rows; i++) {
            int ry = listStartY + i * (rowH + 3);
            boolean hov = isInside(mouseX, mouseY, panelX + 6, ry, panelW - 12, rowH);
            boolean sel = (i == selectedRow) || hov;
            renderRow(context, i, ry, sel);
        }

        // Save button
        boolean hovSave = isInside(mouseX, mouseY, saveX, saveY, saveW, saveH);
        context.fill(saveX, saveY, saveX + saveW, saveY + saveH, hovSave ? ACCENT_BRIGHT : ACCENT);
        context.fill(saveX, saveY, saveX + saveW, saveY + 1, 0x88FFFFFF);
        drawCentered(context, "Сохранить", saveX + saveW / 2.0f, saveY + 6.0f, 0.78f, 0xFF1A140A, false);

        // Compact footer hint
        String hint = (category == Category.PLATE && editingPlate)
                ? "Введите текст номера • Enter"
                : "← → — ракурс камеры • Esc — выход";
        PhoneRenderer.drawFittedCenteredText(context, this.textRenderer, hint,
                panelX + panelW / 2.0f, saveY + saveH + 5, panelW - 12, 0.48f, TEXT_MUTED, false);

        // Compact camera preset switcher bar at bottom-center/right
        int barW = 166;
        int barH = 20;
        int freeCenterX = panelX + panelW + (this.width - (panelX + panelW)) / 2;
        int barX = Math.max(panelX + panelW + 8, Math.min(this.width - barW - 10, freeCenterX - barW / 2));
        int barY = this.height - barH - 12;

        camPrevW = 20;
        camPrevH = barH;
        camPrevX = barX;
        camPrevY = barY;

        camNextW = 20;
        camNextH = barH;
        camNextX = barX + barW - camNextW;
        camNextY = barY;

        context.fill(barX + 1, barY + 2, barX + barW + 1, barY + barH + 2, 0x66000000);
        context.fill(barX, barY, barX + barW, barY + barH, PANEL_BG);
        context.fill(barX, barY, barX + barW, barY + 1, ACCENT);

        boolean hovPrev = isInside(mouseX, mouseY, camPrevX, camPrevY, camPrevW, camPrevH);
        boolean hovNext = isInside(mouseX, mouseY, camNextX, camNextY, camNextW, camNextH);
        context.fill(camPrevX, camPrevY + 1, camPrevX + camPrevW, camPrevY + camPrevH, hovPrev ? 0x88FFBB53 : 0x44222638);
        context.fill(camNextX, camNextY + 1, camNextX + camNextW, camNextY + camNextH, hovNext ? 0x88FFBB53 : 0x44222638);

        drawCentered(context, "◄", camPrevX + camPrevW / 2.0f, camPrevY + 5.5f, 0.72f, ACCENT_BRIGHT, false);
        drawCentered(context, "►", camNextX + camNextW / 2.0f, camNextY + 5.5f, 0.72f, ACCENT_BRIGHT, false);

        String presetLabel = GarageClientController.getCurrentPresetName()
                + "  (" + (GarageClientController.getCameraPresetIndex() + 1)
                + "/" + GarageClientController.CAMERA_PRESETS.length + ")";
        PhoneRenderer.drawFittedCenteredText(context, this.textRenderer, presetLabel,
                barX + barW / 2.0f, barY + 6.5f, barW - camPrevW - camNextW - 8, 0.56f, TEXT_WHITE, false);
    }

    private void renderRow(DrawContext context, int idx, int y, boolean sel) {
        int x = panelX + 6;
        int w = panelW - 12;
        context.fill(x, y, x + w, y + rowH, sel ? ROW_SELECTED : ROW_BG);
        if (sel) {
            context.fill(x, y, x + 2, y + rowH, ACCENT);
        }

        if (category == Category.MAIN) {
            String[] titles = {"ОКРАСКА", "Эмблема", "Колёса", "Обвес", "Характеристики", "Гудки", "Номер"};
            String[] summaries = {
                    RaceTrackManager.CAR_COLOR_NAMES[Math.floorMod(primary, RaceTrackManager.CAR_COLORS.length)],
                    FullCarTuning.EMBLEM_NAMES[emblem],
                    FullCarTuning.RIM_NAMES[rimModel],
                    FullCarTuning.SPOILER_NAMES[spoiler],
                    "Дв." + engine + " • Тр." + transmission,
                    FullCarTuning.HORN_NAMES[horn],
                    plateText
            };
            PhoneRenderer.drawFittedLeftText(context, this.textRenderer, titles[idx],
                    x + 6, y + 5.5f, w / 2 - 4, 0.62f, TEXT_WHITE, false);
            PhoneRenderer.drawFittedLeftText(context, this.textRenderer, summaries[idx] + " ›",
                    x + w / 2, y + 5.8f, w / 2 - 5, 0.50f, sel ? ACCENT_BRIGHT : TEXT_MUTED, false);
            return;
        }

        switch (category) {
            case PAINT -> {
                if (idx == 0) drawColorSelectorRow(context, x, y, w, "Цвет 1", primary);
                else drawColorSelectorRow(context, x, y, w, "Цвет 2", secondary);
            }
            case EMBLEM -> drawValueSelectorRow(context, x, y, w, "Эмблема", FullCarTuning.EMBLEM_NAMES[emblem]);
            case WHEELS -> {
                if (idx == 0) drawValueSelectorRow(context, x, y, w, "Модель", FullCarTuning.RIM_NAMES[rimModel]);
                else if (idx == 1) drawColorSelectorRow(context, x, y, w, "Цвет дисков", rimColor);
                else drawValueSelectorRow(context, x, y, w, "Шины", FullCarTuning.TIRE_NAMES[tires]);
            }
            case BODY -> {
                switch (idx) {
                    case 0 -> drawValueSelectorRow(context, x, y, w, "Спойлер", FullCarTuning.SPOILER_NAMES[spoiler]);
                    case 1 -> drawValueSelectorRow(context, x, y, w, "Передний", FullCarTuning.FRONT_BUMPER_NAMES[frontBumper]);
                    case 2 -> drawValueSelectorRow(context, x, y, w, "Задний", FullCarTuning.REAR_BUMPER_NAMES[rearBumper]);
                    case 3 -> drawValueSelectorRow(context, x, y, w, "Пороги", FullCarTuning.SKIRT_NAMES[skirts]);
                    default -> drawValueSelectorRow(context, x, y, w, "Тонировка", FullCarTuning.TINT_NAMES[tint]);
                }
            }
            case PERF -> {
                switch (idx) {
                    case 0 -> drawValueSelectorRow(context, x, y, w, "Двигатель", engine + "/4");
                    case 1 -> drawValueSelectorRow(context, x, y, w, "Тормоза", brakes + "/4");
                    case 2 -> drawValueSelectorRow(context, x, y, w, "Трансмиссия", transmission + "/4");
                    case 3 -> drawValueSelectorRow(context, x, y, w, "Турбонаддув", turbo > 0 ? "Установлен" : "Нет");
                    case 4 -> drawValueSelectorRow(context, x, y, w, "Подвеска", suspension > 0 ? ("Уровень " + suspension) : "Заводская");
                    case 5 -> drawValueSelectorRow(context, x, y, w, "Нитро", nitro > 0 ? "Установлено" : "Нет");
                    default -> drawValueSelectorRow(context, x, y, w, "Драг", drag > 0 ? "Установлен" : "Нет");
                }
            }
            case HORN -> drawValueSelectorRow(context, x, y, w, "Гудок", FullCarTuning.HORN_NAMES[horn]);
            case PLATE -> {
                if (idx == 0) {
                    PhoneRenderer.drawFittedLeftText(context, this.textRenderer, "Текст номера",
                            x + 6, y + 5.5f, w / 2 - 4, 0.56f, TEXT_MUTED, false);
                    String val = editingPlate ? (plateText + "_") : plateText;
                    PhoneRenderer.drawFittedLeftText(context, this.textRenderer, val,
                            x + w / 2 + 4, y + 5.5f, w / 2 - 8, 0.60f, ACCENT_BRIGHT, true);
                } else if (idx == 1) {
                    drawColorSelectorRow(context, x, y, w, "Цвет фона", plateBg);
                } else {
                    drawColorSelectorRow(context, x, y, w, "Цвет текста", plateFg);
                }
            }
            default -> {
            }
        }
    }

    private void drawColorSelectorRow(DrawContext context, int x, int y, int w, String label, int colorIndex) {
        int safeIdx = Math.floorMod(colorIndex, RaceTrackManager.CAR_COLORS.length);
        int rgb = RaceTrackManager.CAR_COLORS[safeIdx];
        String name = RaceTrackManager.CAR_COLOR_NAMES[safeIdx];

        PhoneRenderer.drawFittedLeftText(context, this.textRenderer, label,
                x + 6, y + 5.8f, 52, 0.54f, TEXT_MUTED, false);

        int prevX = x + w - arrowW * 2 - 74;
        int nextX = x + w - arrowW - 2;
        drawMiniArrow(context, prevX, y + 2, "‹");
        drawMiniArrow(context, nextX, y + 2, "›");

        int swX = prevX + arrowW + 3;
        context.fill(swX - 1, y + 3, swX + 10, y + 14, 0x88FFFFFF);
        context.fill(swX, y + 4, swX + 9, y + 13, 0xFF000000 | rgb);
        PhoneRenderer.drawFittedLeftText(context, this.textRenderer, name,
                swX + 12, y + 6.0f, (nextX - (swX + 14)), 0.50f, TEXT_WHITE, false);
    }

    private void drawValueSelectorRow(DrawContext context, int x, int y, int w, String label, String value) {
        PhoneRenderer.drawFittedLeftText(context, this.textRenderer, label,
                x + 6, y + 5.8f, 56, 0.54f, TEXT_MUTED, false);

        int prevX = x + w - arrowW * 2 - 74;
        int nextX = x + w - arrowW - 2;
        drawMiniArrow(context, prevX, y + 2, "‹");
        drawMiniArrow(context, nextX, y + 2, "›");

        int midX = prevX + arrowW + 2;
        int midW = nextX - midX - 2;
        PhoneRenderer.drawFittedCenteredText(context, this.textRenderer, value,
                midX + midW / 2.0f, y + 6.0f, midW, 0.52f, TEXT_WHITE, false);
    }

    private void drawMiniArrow(DrawContext context, int x, int y, String glyph) {
        context.fill(x, y, x + arrowW, y + rowH - 4, 0xFF222638);
        drawCentered(context, glyph, x + arrowW / 2.0f, y + 3.0f, 0.72f, ACCENT_BRIGHT, false);
    }

    private void adjustRow(int idx, int delta) {
        switch (category) {
            case PAINT -> {
                if (idx == 0) primary = Math.floorMod(primary + delta, RaceTrackManager.CAR_COLORS.length);
                else secondary = Math.floorMod(secondary + delta, RaceTrackManager.CAR_COLORS.length);
            }
            case EMBLEM -> emblem = Math.floorMod(emblem + delta, FullCarTuning.EMBLEM_NAMES.length);
            case WHEELS -> {
                if (idx == 0) rimModel = Math.floorMod(rimModel + delta, FullCarTuning.RIM_NAMES.length);
                else if (idx == 1) rimColor = Math.floorMod(rimColor + delta, RaceTrackManager.CAR_COLORS.length);
                else tires = Math.floorMod(tires + delta, FullCarTuning.TIRE_NAMES.length);
            }
            case BODY -> {
                switch (idx) {
                    case 0 -> spoiler = Math.floorMod(spoiler + delta, FullCarTuning.SPOILER_NAMES.length);
                    case 1 -> frontBumper = Math.floorMod(frontBumper + delta, FullCarTuning.FRONT_BUMPER_NAMES.length);
                    case 2 -> rearBumper = Math.floorMod(rearBumper + delta, FullCarTuning.REAR_BUMPER_NAMES.length);
                    case 3 -> skirts = Math.floorMod(skirts + delta, FullCarTuning.SKIRT_NAMES.length);
                    default -> tint = Math.floorMod(tint + delta, FullCarTuning.TINT_NAMES.length);
                }
            }
            case PERF -> {
                switch (idx) {
                    case 0 -> engine = Math.floorMod(engine + delta, 5);
                    case 1 -> brakes = Math.floorMod(brakes + delta, 5);
                    case 2 -> transmission = Math.floorMod(transmission + delta, 5);
                    case 3 -> turbo = (turbo == 0) ? 1 : 0;
                    case 4 -> suspension = Math.floorMod(suspension + delta, 5);
                    case 5 -> nitro = (nitro == 0) ? 1 : 0;
                    default -> drag = (drag == 0) ? 1 : 0;
                }
            }
            case HORN -> horn = Math.floorMod(horn + delta, FullCarTuning.HORN_NAMES.length);
            case PLATE -> {
                if (idx == 1) plateBg = Math.floorMod(plateBg + delta, RaceTrackManager.CAR_COLORS.length);
                else if (idx == 2) plateFg = Math.floorMod(plateFg + delta, RaceTrackManager.CAR_COLORS.length);
            }
            default -> {
            }
        }
        GarageClientController.sendPreview(buildTuning());
        PhoneSounds.play(PhoneSounds.PHONE_NAV, delta > 0 ? 1.08f : 0.96f, 0.55f);
    }

    private void saveAndExit() {
        if (actionSent) return;
        actionSent = true;
        PhoneSounds.play(PhoneSounds.PHONE_SELECT, 1.18f, 0.78f);
        GarageClientController.sendSaveAndExit(buildTuning());
    }

    private void cancelAndExit() {
        if (actionSent) return;
        actionSent = true;
        PhoneSounds.play(PhoneSounds.PHONE_BACK, 1.0f, 0.65f);
        GarageClientController.sendCancelExit();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || actionSent) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (isInside(mouseX, mouseY, camPrevX, camPrevY, camPrevW, camPrevH)) {
            GarageClientController.cycleCameraPreset(-1);
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 0.96f, 0.55f);
            return true;
        }
        if (isInside(mouseX, mouseY, camNextX, camNextY, camNextW, camNextH)) {
            GarageClientController.cycleCameraPreset(1);
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 1.08f, 0.55f);
            return true;
        }
        if (category != Category.MAIN && isInside(mouseX, mouseY, backX, backY, backW, backH)) {
            editingPlate = false;
            category = Category.MAIN;
            selectedRow = 0;
            PhoneSounds.play(PhoneSounds.PHONE_BACK, 1.0f, 0.6f);
            return true;
        }
        if (isInside(mouseX, mouseY, saveX, saveY, saveW, saveH)) {
            saveAndExit();
            return true;
        }

        int rows = rowCount();
        int x = panelX + 6;
        int w = panelW - 12;
        for (int i = 0; i < rows; i++) {
            int ry = listStartY + i * (rowH + 3);
            if (isInside(mouseX, mouseY, x, ry, w, rowH)) {
                selectedRow = i;
                if (category == Category.MAIN) {
                    Category[] order = {Category.PAINT, Category.EMBLEM, Category.WHEELS, Category.BODY, Category.PERF, Category.HORN, Category.PLATE};
                    category = order[i];
                    selectedRow = 0;
                    editingPlate = false;
                    PhoneSounds.play(PhoneSounds.PHONE_SELECT, 1.05f, 0.65f);
                    return true;
                }
                if (category == Category.PLATE && i == 0) {
                    editingPlate = true;
                    return true;
                }
                editingPlate = false;
                int prevX = x + w - arrowW * 2 - 74;
                int nextX = x + w - arrowW - 2;
                if (mouseX >= prevX && mouseX <= prevX + arrowW + 2) {
                    adjustRow(i, -1);
                } else if (mouseX >= nextX - 2 && mouseX <= nextX + arrowW + 2) {
                    adjustRow(i, 1);
                } else {
                    adjustRow(i, 1);
                }
                return true;
            }
        }
        editingPlate = false;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (category == Category.PLATE && editingPlate) {
            if (plateText.length() < 8 && (Character.isLetterOrDigit(chr) || chr == ' ' || chr == '-')) {
                plateText = plateText + Character.toUpperCase(chr);
                GarageClientController.sendPreview(buildTuning());
            }
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (category == Category.PLATE && editingPlate) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !plateText.isEmpty()) {
                plateText = plateText.substring(0, plateText.length() - 1);
                GarageClientController.sendPreview(buildTuning());
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                editingPlate = false;
                return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (category != Category.MAIN) {
                category = Category.MAIN;
                selectedRow = 0;
                PhoneSounds.play(PhoneSounds.PHONE_BACK, 1.0f, 0.6f);
            } else {
                cancelAndExit();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP) {
            selectedRow = Math.floorMod(selectedRow - 1, rowCount());
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 1.0f, 0.55f);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN) {
            selectedRow = Math.floorMod(selectedRow + 1, rowCount());
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 1.0f, 0.55f);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            GarageClientController.cycleCameraPreset(-1);
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 0.96f, 0.55f);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            GarageClientController.cycleCameraPreset(1);
            PhoneSounds.play(PhoneSounds.PHONE_NAV, 1.08f, 0.55f);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (category == Category.MAIN) {
                Category[] order = {Category.PAINT, Category.EMBLEM, Category.WHEELS, Category.BODY, Category.PERF, Category.HORN, Category.PLATE};
                category = order[selectedRow];
                selectedRow = 0;
                PhoneSounds.play(PhoneSounds.PHONE_SELECT, 1.05f, 0.65f);
            } else {
                saveAndExit();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (!actionSent) {
            cancelAndExit();
        }
        super.close();
    }

    private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private void drawCentered(DrawContext context, String text, float cx, float y, float scale, int color, boolean shadow) {
        MatrixStack m = context.getMatrices();
        m.push();
        m.translate(cx, y, 0.0f);
        m.scale(scale, scale, 1.0f);
        int tw = this.textRenderer.getWidth(text);
        context.drawText(this.textRenderer, text, -tw / 2, 0, color, shadow);
        m.pop();
    }
}
