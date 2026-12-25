package com.litematica3d.gui;

import com.litematica3d.mixin.GuiGraphicsExtractorAccessor;
import com.litematica3d.model.SchematicModelCache;
import com.litematica3d.model.SchematicModelCache.CachedSchematic;
import com.litematica3d.render.SchematicPreviewRenderState;
import com.mojang.blaze3d.platform.InputConstants;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.data.SchematicHolder;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Interactive 3D Schematic Viewer screen for Litematica.
 * Mirrors Litematica's folder-based schematic browser (syncing with the current
 * "schematic_load" directory) and renders the selected schematic in 3D.
 */
public class Schematic3DViewerScreen extends Screen {
    private static final String BROWSER_CONTEXT = "schematic_load";
    private static final int SIDEBAR_WIDTH = 210;
    private static final int PADDING = 8;
    private static final int TOP_BAR_HEIGHT = 26;
    private static final int NAV_BAR_HEIGHT = 20;
    private static final int BOTTOM_BAR_HEIGHT = 32;
    private static final int ENTRY_HEIGHT = 17;

    private enum EntryKind {
        PARENT_DIR,
        DIRECTORY,
        FILE,
        LOADED_SCHEMATIC
    }

    private record BrowserEntry(
            EntryKind kind,
            String displayName,
            Path path,
            LitematicaSchematic loadedSchematic
    ) {}

    private final Screen parent;
    private final List<BrowserEntry> allEntries = new ArrayList<>();
    private final List<BrowserEntry> filteredEntries = new ArrayList<>();

    private Path baseDir;
    private Path currentDir;
    private boolean showLoadedOnly = false;

    private EditBox searchBox;
    private Button upButton;
    private Button homeButton;
    private Button modeToggleButton;
    private Button autoRotateButton;
    private Button yMinDecButton, yMinIncButton, yMaxDecButton, yMaxIncButton, allLayersButton;

    private int selectedIndex = -1;
    private Path selectedPath = null;
    private double listScroll = 0.0;

    private CachedSchematic activeModel;
    private String statusMessage;

    // Camera state
    private float yaw = -35.0f;
    private float pitch = 25.0f;
    private float zoom = 1.0f;
    private float panX = 0.0f;
    private float panY = 0.0f;
    private boolean autoRotate = false;

    // Layer filter
    private int minYFilter = 0;
    private int maxYFilter = 255;

    // Drag tracking
    private int activeDragButton = -1;

    public Schematic3DViewerScreen(Screen parent) {
        super(Component.translatable("litematica3d.screen.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();

        this.baseDir = DataManager.getSchematicsBaseDirectory();
        if (this.currentDir == null) {
            Path cached = DataManager.getDirectoryCache().getCurrentDirectoryForContext(BROWSER_CONTEXT);
            if (cached != null && Files.isDirectory(cached)) {
                this.currentDir = cached;
            } else {
                this.currentDir = this.baseDir;
            }
        }

        int sidebarInnerW = SIDEBAR_WIDTH - PADDING * 2;
        int navY = TOP_BAR_HEIGHT;

        // Navigation buttons: Up, Home, Folders/Loaded toggle
        this.upButton = this.addRenderableWidget(Button.builder(Component.literal("↑"), btn -> navigateUp())
                .bounds(PADDING, navY, 20, 18).build());
        this.homeButton = this.addRenderableWidget(Button.builder(Component.literal("⌂"), btn -> navigateHome())
                .bounds(PADDING + 22, navY, 20, 18).build());

        // Search box on the right side of the nav row
        int searchX = PADDING + 46;
        int searchW = sidebarInnerW - 46;
        this.searchBox = new EditBox(
                this.font,
                searchX,
                navY,
                searchW,
                18,
                Component.translatable("litematica3d.sidebar.search")
        );
        this.searchBox.setHint(Component.translatable("litematica3d.sidebar.search"));
        this.searchBox.setMaxLength(80);
        this.searchBox.setResponder(query -> applyFilter());
        this.addRenderableWidget(this.searchBox);

        // Bottom of sidebar: Mode toggle (Folders / Loaded) + Refresh
        int bottomY = this.height - BOTTOM_BAR_HEIGHT + 6;
        int halfW = (sidebarInnerW - 4) / 2;
        this.modeToggleButton = this.addRenderableWidget(Button.builder(
                getModeToggleLabel(),
                btn -> {
                    this.showLoadedOnly = !this.showLoadedOnly;
                    btn.setMessage(getModeToggleLabel());
                    refreshBrowser();
                }
        ).bounds(PADDING, bottomY, halfW, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("litematica3d.sidebar.refresh"),
                btn -> refreshBrowser()
        ).bounds(PADDING + halfW + 4, bottomY, sidebarInnerW - halfW - 4, 20).build());

        // Viewport bottom toolbar buttons
        int vpX = SIDEBAR_WIDTH + PADDING;
        int curX = vpX;

        this.yMinDecButton = this.addRenderableWidget(Button.builder(Component.literal("Ymin-"), btn -> adjustMinY(-1))
                .bounds(curX, bottomY, 40, 20).build());
        curX += 42;
        this.yMinIncButton = this.addRenderableWidget(Button.builder(Component.literal("Ymin+"), btn -> adjustMinY(1))
                .bounds(curX, bottomY, 40, 20).build());
        curX += 44;
        this.yMaxDecButton = this.addRenderableWidget(Button.builder(Component.literal("Ymax-"), btn -> adjustMaxY(-1))
                .bounds(curX, bottomY, 40, 20).build());
        curX += 42;
        this.yMaxIncButton = this.addRenderableWidget(Button.builder(Component.literal("Ymax+"), btn -> adjustMaxY(1))
                .bounds(curX, bottomY, 40, 20).build());
        curX += 44;

        this.allLayersButton = this.addRenderableWidget(Button.builder(
                Component.translatable("litematica3d.controls.all_layers"),
                btn -> resetLayers()
        ).bounds(curX, bottomY, 64, 20).build());
        curX += 68;

        this.autoRotateButton = this.addRenderableWidget(Button.builder(
                getAutoRotateLabel(),
                btn -> {
                    this.autoRotate = !this.autoRotate;
                    btn.setMessage(getAutoRotateLabel());
                }
        ).bounds(curX, bottomY, 108, 20).build());
        curX += 112;

        this.addRenderableWidget(Button.builder(
                Component.translatable("litematica3d.controls.reset"),
                btn -> resetCamera()
        ).bounds(curX, bottomY, 76, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.translatable("litematica3d.controls.close"),
                btn -> onClose()
        ).bounds(this.width - 74 - PADDING, bottomY, 74, 20).build());

        refreshBrowser();
        updateLayerButtonsState();
    }

    private Component getModeToggleLabel() {
        return Component.translatable(this.showLoadedOnly
                ? "litematica3d.sidebar.mode_loaded"
                : "litematica3d.sidebar.mode_folders");
    }

    private Component getAutoRotateLabel() {
        return Component.translatable(this.autoRotate
                ? "litematica3d.controls.autorotate_on"
                : "litematica3d.controls.autorotate_off");
    }

    private void navigateTo(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        this.currentDir = dir.toAbsolutePath().normalize();
        DataManager.getDirectoryCache().setCurrentDirectoryForContext(BROWSER_CONTEXT, this.currentDir);
        this.selectedIndex = -1;
        this.listScroll = 0.0;
        refreshBrowser();
    }

    private void navigateUp() {
        if (this.showLoadedOnly || this.currentDir == null) {
            return;
        }
        Path parentDir = this.currentDir.getParent();
        if (parentDir != null) {
            navigateTo(parentDir);
        }
    }

    private void navigateHome() {
        this.showLoadedOnly = false;
        if (this.modeToggleButton != null) {
            this.modeToggleButton.setMessage(getModeToggleLabel());
        }
        if (this.baseDir != null) {
            navigateTo(this.baseDir);
        }
    }

    private boolean canNavigateUp() {
        if (this.showLoadedOnly || this.currentDir == null) {
            return false;
        }
        if (this.baseDir != null) {
            Path normCur = this.currentDir.toAbsolutePath().normalize();
            Path normBase = this.baseDir.toAbsolutePath().normalize();
            return !normCur.equals(normBase) && normCur.getParent() != null;
        }
        return this.currentDir.getParent() != null;
    }

    private void refreshBrowser() {
        this.allEntries.clear();

        if (this.showLoadedOnly) {
            Collection<LitematicaSchematic> loaded = SchematicHolder.getInstance().getAllSchematics();
            List<BrowserEntry> loadedList = new ArrayList<>();
            for (LitematicaSchematic schematic : loaded) {
                Path file = schematic.getFile();
                String metaName = schematic.getMetadata() != null ? schematic.getMetadata().getName() : null;
                String name = (metaName != null && !metaName.isBlank())
                        ? metaName
                        : (file != null ? stripExtension(file.getFileName().toString()) : "Schematic");
                loadedList.add(new BrowserEntry(EntryKind.LOADED_SCHEMATIC, name, file, schematic));
            }
            loadedList.sort(Comparator.comparing(e -> e.displayName().toLowerCase(Locale.ROOT)));
            this.allEntries.addAll(loadedList);
        } else {
            if (canNavigateUp()) {
                this.allEntries.add(new BrowserEntry(
                        EntryKind.PARENT_DIR,
                        Component.translatable("litematica3d.sidebar.up").getString(),
                        this.currentDir.getParent(),
                        null
                ));
            }

            if (this.currentDir != null && Files.isDirectory(this.currentDir)) {
                List<Path> dirs = new ArrayList<>();
                List<Path> files = new ArrayList<>();
                try (Stream<Path> list = Files.list(this.currentDir)) {
                    list.forEach(p -> {
                        if (Files.isDirectory(p)) {
                            dirs.add(p);
                        } else if (Files.isRegularFile(p) && isSupportedSchematicFile(p)) {
                            files.add(p);
                        }
                    });
                } catch (IOException ignored) {
                }

                Comparator<Path> byName = Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT));
                dirs.sort(byName);
                files.sort(byName);

                for (Path d : dirs) {
                    this.allEntries.add(new BrowserEntry(EntryKind.DIRECTORY, d.getFileName().toString(), d, null));
                }
                for (Path f : files) {
                    this.allEntries.add(new BrowserEntry(EntryKind.FILE, stripExtension(f.getFileName().toString()), f, null));
                }
            }
        }

        if (this.upButton != null) {
            this.upButton.active = canNavigateUp();
        }
        if (this.homeButton != null) {
            this.homeButton.active = this.baseDir != null;
        }

        applyFilter();
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static boolean isSupportedSchematicFile(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".litematic")
                || name.endsWith(".schem")
                || name.endsWith(".schematic")
                || name.endsWith(".nbt");
    }

    private void applyFilter() {
        String query = this.searchBox != null ? this.searchBox.getValue().trim().toLowerCase(Locale.ROOT) : "";
        this.filteredEntries.clear();
        for (BrowserEntry entry : this.allEntries) {
            if (entry.kind() == EntryKind.PARENT_DIR || query.isEmpty() || entry.displayName().toLowerCase(Locale.ROOT).contains(query)) {
                this.filteredEntries.add(entry);
            }
        }
        this.listScroll = 0.0;
        this.selectedIndex = -1;
        if (this.selectedPath != null) {
            for (int i = 0; i < this.filteredEntries.size(); i++) {
                if (this.selectedPath.equals(this.filteredEntries.get(i).path())) {
                    this.selectedIndex = i;
                    break;
                }
            }
        }
    }

    private void handleEntryClick(int index) {
        if (index < 0 || index >= this.filteredEntries.size()) {
            return;
        }
        BrowserEntry entry = this.filteredEntries.get(index);
        if (entry.kind() == EntryKind.PARENT_DIR || entry.kind() == EntryKind.DIRECTORY) {
            navigateTo(entry.path());
            return;
        }

        this.selectedIndex = index;
        this.selectedPath = entry.path();
        this.statusMessage = Component.translatable("litematica3d.info.loading").getString();

        try {
            LitematicaSchematic schematic = entry.loadedSchematic();
            if (schematic == null && entry.path() != null) {
                Path parentDir = entry.path().getParent();
                String fileName = entry.path().getFileName().toString();
                schematic = LitematicaSchematic.createFromFile(parentDir, fileName);
            }
            if (schematic == null) {
                this.activeModel = null;
                this.statusMessage = Component.translatable("litematica3d.info.load_error", entry.displayName()).getString();
                updateLayerButtonsState();
                return;
            }
            this.activeModel = SchematicModelCache.build(schematic, entry.displayName());
            this.statusMessage = null;
            resetCamera();
            resetLayers();
        } catch (Exception e) {
            this.activeModel = null;
            this.statusMessage = Component.translatable("litematica3d.info.load_error", e.getMessage() != null ? e.getMessage() : "Error").getString();
        }
        updateLayerButtonsState();
    }

    private void resetCamera() {
        this.yaw = -35.0f;
        this.pitch = 25.0f;
        this.zoom = 1.0f;
        this.panX = 0.0f;
        this.panY = 0.0f;
    }

    private void resetLayers() {
        if (this.activeModel == null) {
            this.minYFilter = 0;
            this.maxYFilter = 255;
        } else {
            this.minYFilter = 0;
            this.maxYFilter = Math.max(0, this.activeModel.sizeY() - 1);
        }
    }

    private void adjustMinY(int delta) {
        if (this.activeModel == null) return;
        int maxLayer = Math.max(0, this.activeModel.sizeY() - 1);
        this.minYFilter = Math.max(0, Math.min(this.maxYFilter, this.minYFilter + delta));
        if (this.minYFilter > maxLayer) this.minYFilter = maxLayer;
    }

    private void adjustMaxY(int delta) {
        if (this.activeModel == null) return;
        int maxLayer = Math.max(0, this.activeModel.sizeY() - 1);
        this.maxYFilter = Math.max(this.minYFilter, Math.min(maxLayer, this.maxYFilter + delta));
    }

    private void updateLayerButtonsState() {
        boolean hasModel = this.activeModel != null;
        if (this.yMinDecButton != null) this.yMinDecButton.active = hasModel;
        if (this.yMinIncButton != null) this.yMinIncButton.active = hasModel;
        if (this.yMaxDecButton != null) this.yMaxDecButton.active = hasModel;
        if (this.yMaxIncButton != null) this.yMaxIncButton.active = hasModel;
        if (this.allLayersButton != null) this.allLayersButton.active = hasModel;
    }

    private int breadcrumbY() {
        return TOP_BAR_HEIGHT + NAV_BAR_HEIGHT + 2;
    }

    private int listTop() {
        return breadcrumbY() + 14;
    }

    private int listBottom() {
        return this.height - BOTTOM_BAR_HEIGHT - 4;
    }

    private int vpX0() {
        return SIDEBAR_WIDTH + PADDING;
    }

    private int vpY0() {
        return TOP_BAR_HEIGHT;
    }

    private int vpX1() {
        return this.width - PADDING;
    }

    private int vpY1() {
        return this.height - BOTTOM_BAR_HEIGHT - 2;
    }

    private String getBreadcrumbText() {
        if (this.showLoadedOnly) {
            return Component.translatable("litematica3d.sidebar.mode_loaded").getString();
        }
        if (this.currentDir == null) {
            return "schematics";
        }
        Path normCur = this.currentDir.toAbsolutePath().normalize();
        if (this.baseDir != null) {
            Path normBase = this.baseDir.toAbsolutePath().normalize();
            if (normCur.equals(normBase)) {
                return normBase.getFileName().toString();
            }
            if (normCur.startsWith(normBase)) {
                String rel = normBase.relativize(normCur).toString().replace('\\', '/');
                return normBase.getFileName().toString() + " / " + rel.replace("/", " / ");
            }
        }
        return normCur.getFileName() != null ? normCur.getFileName().toString() : normCur.toString();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xCC101318);

        // Title bar
        graphics.fill(0, 0, this.width, TOP_BAR_HEIGHT - 2, 0xE0181C24);
        graphics.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);

        // Breadcrumb bar above file list
        int left = PADDING;
        int right = SIDEBAR_WIDTH - PADDING;
        int bcY = breadcrumbY();
        graphics.fill(left, bcY, right, bcY + 12, 0xCC181E29);
        String bcText = this.font.plainSubstrByWidth(getBreadcrumbText(), right - left - 6);
        graphics.text(this.font, bcText, left + 3, bcY + 2, 0xFF93C5FD);

        // Sidebar list panel
        graphics.fill(left - 1, listTop() - 1, right + 1, listBottom() + 1, 0xB0141820);
        renderBrowserList(graphics, mouseX, mouseY);

        // 3D Viewport panel
        int x0 = vpX0();
        int y0 = vpY0();
        int x1 = vpX1();
        int y1 = vpY1();
        graphics.fill(x0, y0, x1, y1, 0xE00C0F14);
        graphics.fill(x0, y0, x1, y0 + 1, 0xFF2D3545);
        graphics.fill(x0, y1 - 1, x1, y1, 0xFF2D3545);
        graphics.fill(x0, y0, x0 + 1, y1, 0xFF2D3545);
        graphics.fill(x1 - 1, y0, x1, y1, 0xFF2D3545);

        if (this.autoRotate && this.activeDragButton == -1) {
            this.yaw = (this.yaw + partialTick * 0.6f) % 360.0f;
        }

        if (this.activeModel != null && x1 > x0 + 10 && y1 > y0 + 10) {
            float vpW = x1 - x0;
            float vpH = y1 - y0;
            float baseScale = (Math.min(vpW, vpH) * 0.36f) / Math.max(1.0f, this.activeModel.boundingRadius());
            float finalScale = Math.max(0.5f, baseScale * this.zoom);

            SchematicPreviewRenderState pipState = SchematicPreviewRenderState.create(
                    this.activeModel,
                    this.yaw,
                    this.pitch,
                    this.panX,
                    this.panY,
                    this.minYFilter,
                    this.maxYFilter,
                    x0 + 1,
                    y0 + 1,
                    x1 - 1,
                    y1 - 1,
                    finalScale
            );
            ((GuiGraphicsExtractorAccessor) graphics).litematica3d$getGuiRenderState().addPicturesInPictureState(pipState);

            renderViewportOverlay(graphics, x0, y0, x1, y1);
        } else {
            String msg = this.statusMessage != null
                    ? this.statusMessage
                    : Component.translatable("litematica3d.info.select_prompt").getString();
            graphics.centeredText(this.font, msg, (x0 + x1) / 2, (y0 + y1) / 2 - 4, 0xFFB0B8C8);
        }

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void renderBrowserList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int top = listTop();
        int bottom = listBottom();
        int left = PADDING;
        int right = SIDEBAR_WIDTH - PADDING;

        if (this.filteredEntries.isEmpty()) {
            graphics.centeredText(
                    this.font,
                    Component.translatable("litematica3d.sidebar.empty"),
                    (left + right) / 2,
                    top + 16,
                    0xFF8892A4
            );
            return;
        }

        int visibleHeight = bottom - top;
        int maxScroll = Math.max(0, this.filteredEntries.size() * ENTRY_HEIGHT - visibleHeight);
        this.listScroll = Math.max(0.0, Math.min(maxScroll, this.listScroll));

        int startIdx = Math.max(0, (int) (this.listScroll / ENTRY_HEIGHT));
        int y = top - (int) (this.listScroll % ENTRY_HEIGHT);

        for (int i = startIdx; i < this.filteredEntries.size() && y < bottom; i++) {
            BrowserEntry entry = this.filteredEntries.get(i);
            int rowTop = Math.max(top, y);
            int rowBottom = Math.min(bottom, y + ENTRY_HEIGHT - 1);

            if (rowBottom > rowTop + 4) {
                boolean selected = (i == this.selectedIndex);
                boolean hovered = mouseX >= left && mouseX <= right && mouseY >= rowTop && mouseY < rowBottom;

                int bg = selected ? 0xCC2A5298 : (hovered ? 0x80263042 : (i % 2 == 0 ? 0x381D222D : 0x20181C24));
                graphics.fill(left, rowTop, right, rowBottom, bg);

                if (y >= top && y + 12 <= bottom) {
                    int iconX = left + 3;
                    int iconY = y + 3;
                    if (entry.kind() == EntryKind.DIRECTORY || entry.kind() == EntryKind.PARENT_DIR) {
                        drawFolderIcon(graphics, iconX, iconY);
                    } else {
                        drawSchematicIcon(graphics, iconX, iconY);
                    }

                    int textColor = (entry.kind() == EntryKind.DIRECTORY || entry.kind() == EntryKind.PARENT_DIR)
                            ? 0xFFFFE082
                            : 0xFFE6ECF5;
                    String label = this.font.plainSubstrByWidth(entry.displayName(), right - left - 20);
                    graphics.text(this.font, label, left + 17, y + 4, textColor);
                }
            }
            y += ENTRY_HEIGHT;
        }
    }

    private static void drawFolderIcon(GuiGraphicsExtractor graphics, int x, int y) {
        // Tab + folder body matching Litematica's yellow folder look
        graphics.fill(x, y + 1, x + 5, y + 3, 0xFFEAB308);
        graphics.fill(x, y + 2, x + 11, y + 10, 0xFFFACC15);
        graphics.fill(x + 1, y + 3, x + 10, y + 9, 0xFFFDE047);
    }

    private void drawSchematicIcon(GuiGraphicsExtractor graphics, int x, int y) {
        // Blue [L] badge matching Litematica's schematic file icon
        graphics.fill(x, y, x + 11, y + 10, 0xFF2563EB);
        graphics.fill(x + 1, y + 1, x + 10, y + 9, 0xFF3B82F6);
        graphics.text(this.font, "L", x + 3, y + 1, 0xFFFFFFFF, false);
    }

    private void renderViewportOverlay(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
        CachedSchematic m = this.activeModel;
        int infoX = x0 + 8;
        int infoY = y0 + 8;

        graphics.text(this.font, "§l" + m.name(), infoX, infoY, 0xFFFFFFFF);
        graphics.text(this.font, Component.translatable("litematica3d.info.author", m.author()), infoX, infoY + 11, 0xFFB8C2D4);
        graphics.text(this.font, Component.translatable("litematica3d.info.size", m.sizeX(), m.sizeY(), m.sizeZ()), infoX, infoY + 22, 0xFFB8C2D4);
        graphics.text(this.font, Component.translatable("litematica3d.info.blocks", m.totalNonAirBlocks(), m.renderedBlockCount()), infoX, infoY + 33, 0xFFB8C2D4);
        graphics.text(this.font, Component.translatable("litematica3d.info.regions", m.subregionCount()), infoX, infoY + 44, 0xFFB8C2D4);
        graphics.text(this.font, Component.translatable("litematica3d.info.layers", this.minYFilter, this.maxYFilter), infoX, infoY + 55, 0xFF8CD4FF);

        Component hint = Component.translatable("litematica3d.info.hint");
        graphics.text(this.font, hint, x1 - this.font.width(hint) - 8, y1 - 14, 0xFF8892A4);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        int button = event.button();

        if (button == InputConstants.MOUSE_BUTTON_LEFT
                && mx >= PADDING && mx <= SIDEBAR_WIDTH - PADDING
                && my >= listTop() && my < listBottom()) {
            int idx = (int) ((my - listTop() + this.listScroll) / ENTRY_HEIGHT);
            if (idx >= 0 && idx < this.filteredEntries.size()) {
                handleEntryClick(idx);
                return true;
            }
        }

        if (isInViewport(mx, my)) {
            if (doubleClick && button == InputConstants.MOUSE_BUTTON_LEFT) {
                resetCamera();
                return true;
            }
            this.activeDragButton = button;
            return true;
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.activeDragButton = -1;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (this.activeDragButton != -1) {
            boolean shift = Minecraft.getInstance().hasShiftDown();
            if (this.activeDragButton == InputConstants.MOUSE_BUTTON_RIGHT || (this.activeDragButton == InputConstants.MOUSE_BUTTON_LEFT && shift)) {
                float factor = Math.max(0.05f, 1.0f / (this.zoom * 8.0f));
                this.panX += (float) dx * factor;
                this.panY += (float) dy * factor;
            } else if (this.activeDragButton == InputConstants.MOUSE_BUTTON_LEFT) {
                this.yaw = (this.yaw + (float) dx * 0.65f) % 360.0f;
                this.pitch = Math.max(-89.0f, Math.min(89.0f, this.pitch + (float) dy * 0.65f));
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (mx >= PADDING && mx <= SIDEBAR_WIDTH - PADDING && my >= listTop() && my < listBottom()) {
            this.listScroll -= scrollY * ENTRY_HEIGHT * 1.5;
            return true;
        }
        if (isInViewport(mx, my)) {
            float factor = scrollY > 0 ? 1.12f : 0.89f;
            this.zoom = Math.max(0.15f, Math.min(12.0f, this.zoom * factor));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean isInViewport(double mx, double my) {
        return mx >= vpX0() && mx <= vpX1() && my >= vpY0() && my <= vpY1();
    }
}
