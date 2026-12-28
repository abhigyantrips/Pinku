import 'dart:math' as math;

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter95/flutter95.dart';

/// Classic Windows 95 etched group box with a caption overlapping the top border.
class Win95GroupBox extends StatelessWidget {
  const Win95GroupBox({
    super.key,
    required this.title,
    required this.child,
    this.padding = const EdgeInsets.fromLTRB(10, 14, 10, 10),
  });

  final String title;
  final Widget child;
  final EdgeInsetsGeometry padding;

  @override
  Widget build(BuildContext context) {
    return Stack(
      clipBehavior: Clip.none,
      children: [
        Container(
          width: double.infinity,
          margin: const EdgeInsets.only(top: 7),
          decoration: BoxDecoration(
            border: Border.all(color: Flutter95.white, width: 1),
          ),
          child: Container(
            width: double.infinity,
            transform: Matrix4.translationValues(-1, -1, 0),
            decoration: BoxDecoration(
              border: Border.all(color: Flutter95.grays[3], width: 1),
            ),
            padding: padding,
            child: child,
          ),
        ),
        Positioned(
          left: 10,
          top: 0,
          child: Container(
            color: Flutter95.background,
            padding: const EdgeInsets.symmetric(horizontal: 4),
            child: Text(
              title,
              style: Flutter95.textStyle.copyWith(
                fontSize: 12,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// Authentic Windows 95 property-sheet tab bar + raised tab body container.
class Win95TabView extends StatelessWidget {
  const Win95TabView({
    super.key,
    required this.tabs,
    required this.selectedIndex,
    required this.onTabSelected,
    required this.child,
  });

  final List<String> tabs;
  final int selectedIndex;
  final ValueChanged<int> onTabSelected;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      children: [
        SizedBox(
          height: 30,
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: List.generate(tabs.length, (i) {
              final selected = i == selectedIndex;
              return Expanded(
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: () => onTabSelected(i),
                  child: Container(
                    height: selected ? 30 : 26,
                    margin: EdgeInsets.only(
                      left: i == 0 ? 0 : 1,
                      top: selected ? 0 : 4,
                    ),
                    decoration: BoxDecoration(
                      color: Flutter95.background,
                      border: Border(
                        top: const BorderSide(
                          color: Flutter95.white,
                          width: 1.5,
                        ),
                        left: const BorderSide(
                          color: Flutter95.white,
                          width: 1.5,
                        ),
                        right: BorderSide(
                          color: Flutter95.grays[3],
                          width: 1.5,
                        ),
                        bottom: selected
                            ? BorderSide(
                                color: Flutter95.background,
                                width: 1.5,
                              )
                            : const BorderSide(
                                color: Flutter95.white,
                                width: 1.5,
                              ),
                      ),
                    ),
                    alignment: Alignment.center,
                    padding: const EdgeInsets.symmetric(horizontal: 4),
                    child: Text(
                      tabs[i],
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Flutter95.textStyle.copyWith(
                        fontSize: 12,
                        fontWeight:
                            selected ? FontWeight.bold : FontWeight.normal,
                      ),
                    ),
                  ),
                ),
              );
            }),
          ),
        ),
        Container(
          decoration: BoxDecoration(
            color: Flutter95.background,
            border: Border(
              top: const BorderSide(color: Flutter95.white, width: 1.5),
              left: const BorderSide(color: Flutter95.white, width: 1.5),
              right: BorderSide(color: Flutter95.grays[3], width: 1.5),
              bottom: BorderSide(color: Flutter95.grays[3], width: 1.5),
            ),
          ),
          child: Container(
            decoration: BoxDecoration(
              border: Border(
                right: BorderSide(color: Flutter95.grays[2], width: 1),
                bottom: BorderSide(color: Flutter95.grays[2], width: 1),
              ),
            ),
            padding: const EdgeInsets.all(10),
            child: child,
          ),
        ),
      ],
    );
  }
}

/// Classic Windows 95 segmented navy-blue progress bar.
class Win95ProgressBar extends StatelessWidget {
  const Win95ProgressBar({
    super.key,
    required this.percent,
    this.height = 20,
  });

  final int percent;
  final double height;

  @override
  Widget build(BuildContext context) {
    final clamped = percent.clamp(0, 100);
    return Elevation95(
      type: Elevation95Type.down,
      child: Container(
        height: height,
        color: Flutter95.background,
        padding: const EdgeInsets.all(2),
        child: LayoutBuilder(
          builder: (context, constraints) {
            const blockW = 9.0;
            const gap = 2.0;
            final totalSlots = math.max(
              1,
              ((constraints.maxWidth + gap) / (blockW + gap)).floor(),
            );
            final filledSlots = ((clamped / 100.0) * totalSlots).round();
            return Row(
              children: List.generate(filledSlots, (index) {
                return Container(
                  width: blockW,
                  height: double.infinity,
                  margin: EdgeInsets.only(right: index < totalSlots - 1 ? gap : 0),
                  color: Flutter95.headerDark,
                );
              }),
            );
          },
        ),
      ),
    );
  }
}

/// Authentic Windows 95 trackbar slider with sunken groove, tick marks, and raised bevel thumb.
class Win95Slider extends StatelessWidget {
  const Win95Slider({
    super.key,
    required this.label,
    required this.valueText,
    required this.value,
    required this.min,
    required this.max,
    required this.onChanged,
    this.divisions = 10,
  });

  final String label;
  final String valueText;
  final double value;
  final double min;
  final double max;
  final ValueChanged<double> onChanged;
  final int divisions;

  void _updateFromDx(double dx, double width) {
    if (width <= 0) return;
    final t = (dx / width).clamp(0.0, 1.0);
    onChanged(min + t * (max - min));
  }

  @override
  Widget build(BuildContext context) {
    final fraction =
        ((value - min) / (max - min == 0 ? 1 : max - min)).clamp(0.0, 1.0);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(
              label,
              style: Flutter95.textStyle.copyWith(fontSize: 12),
            ),
            Elevation95(
              type: Elevation95Type.down,
              child: Container(
                color: Flutter95.white,
                padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
                constraints: const BoxConstraints(minWidth: 46),
                alignment: Alignment.centerRight,
                child: Text(
                  valueText,
                  style: Flutter95.textStyle.copyWith(
                    fontSize: 12,
                    fontFamily: 'monospace',
                  ),
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 2),
        LayoutBuilder(
          builder: (context, constraints) {
            const thumbW = 14.0;
            final usableW = math.max(1.0, constraints.maxWidth - thumbW);
            final thumbLeft = fraction * usableW;

            return GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTapDown: (d) =>
                  _updateFromDx(d.localPosition.dx - thumbW / 2, usableW),
              onHorizontalDragStart: (d) =>
                  _updateFromDx(d.localPosition.dx - thumbW / 2, usableW),
              onHorizontalDragUpdate: (d) =>
                  _updateFromDx(d.localPosition.dx - thumbW / 2, usableW),
              child: SizedBox(
                height: 34,
                child: Stack(
                  alignment: Alignment.centerLeft,
                  children: [
                    // Groove
                    Positioned(
                      left: thumbW / 2,
                      right: thumbW / 2,
                      top: 9,
                      child: Elevation95(
                        type: Elevation95Type.down,
                        child: Container(
                          height: 4,
                          color: Flutter95.grays[1],
                        ),
                      ),
                    ),
                    // Tick marks
                    Positioned(
                      left: thumbW / 2,
                      right: thumbW / 2,
                      bottom: 2,
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: List.generate(
                          divisions + 1,
                          (_) => Container(
                            width: 1,
                            height: 4,
                            color: Flutter95.grays[3],
                          ),
                        ),
                      ),
                    ),
                    // Raised bevel thumb
                    Positioned(
                      left: thumbLeft,
                      top: 2,
                      child: Elevation95(
                        type: Elevation95Type.up,
                        child: Container(
                          width: thumbW - 4,
                          height: 18,
                          color: Flutter95.background,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            );
          },
        ),
      ],
    );
  }
}

/// Classic Windows 95 radio button option.
class Win95RadioOption extends StatelessWidget {
  const Win95RadioOption({
    super.key,
    required this.selected,
    required this.label,
    required this.onTap,
    this.trailing,
  });

  final bool selected;
  final String label;
  final VoidCallback onTap;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            CustomPaint(
              size: const Size.square(14),
              painter: _Win95RadioPainter(selected: selected),
            ),
            const SizedBox(width: 6),
            Flexible(
              child: Text(
                label,
                style: Flutter95.textStyle.copyWith(fontSize: 12),
                overflow: TextOverflow.ellipsis,
              ),
            ),
            if (trailing != null) ...[
              const SizedBox(width: 6),
              trailing!,
            ],
          ],
        ),
      ),
    );
  }
}

class _Win95RadioPainter extends CustomPainter {
  const _Win95RadioPainter({required this.selected});

  final bool selected;

  @override
  void paint(Canvas canvas, Size size) {
    final center = Offset(size.width / 2, size.height / 2);
    final r = size.width / 2;
    final rect = Rect.fromCircle(center: center, radius: r - 0.75);

    // White interior
    canvas.drawCircle(center, r - 1.5, Paint()..color = Flutter95.white);

    // Top-left dark bevel arc
    canvas.drawArc(
      rect,
      math.pi * 0.75,
      math.pi,
      false,
      Paint()
        ..color = Flutter95.grays[3]
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5,
    );
    // Inner top-left shadow arc
    canvas.drawArc(
      Rect.fromCircle(center: center, radius: r - 2.0),
      math.pi * 0.75,
      math.pi,
      false,
      Paint()
        ..color = Flutter95.black
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.0,
    );
    // Bottom-right white highlight arc
    canvas.drawArc(
      rect,
      -math.pi * 0.25,
      math.pi,
      false,
      Paint()
        ..color = Flutter95.white
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5,
    );

    if (selected) {
      canvas.drawCircle(center, 2.6, Paint()..color = Flutter95.black);
    }
  }

  @override
  bool shouldRepaint(covariant _Win95RadioPainter oldDelegate) =>
      oldDelegate.selected != selected;
}

/// Classic Windows 95 ComboBox backed by flutter95's showMenu95 dropdown.
class Win95SelectBox<T> extends StatelessWidget {
  const Win95SelectBox({
    super.key,
    required this.valueLabel,
    required this.items,
    required this.onSelected,
  });

  final String valueLabel;
  final List<MenuEntry95<T>> items;
  final ValueChanged<T> onSelected;

  void _openMenu(BuildContext context) {
    final box = context.findRenderObject() as RenderBox?;
    if (box == null) return;
    final offset = box.localToGlobal(Offset.zero);
    final overlay = Overlay.of(context).context.findRenderObject() as RenderBox;
    final rect = RelativeRect.fromRect(
      Rect.fromLTWH(
        offset.dx,
        offset.dy + box.size.height,
        box.size.width,
        0,
      ),
      Offset.zero & overlay.size,
    );
    showMenu95<T>(context, rect, items).then((selected) {
      if (selected != null) {
        onSelected(selected);
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: () => _openMenu(context),
      child: Elevation95(
        type: Elevation95Type.down,
        child: Container(
          height: 28,
          color: Flutter95.white,
          child: Row(
            children: [
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  child: Text(
                    valueLabel,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Flutter95.textStyle.copyWith(fontSize: 13),
                  ),
                ),
              ),
              Elevation95(
                type: Elevation95Type.up,
                child: Container(
                  width: 22,
                  height: double.infinity,
                  color: Flutter95.background,
                  alignment: Alignment.center,
                  child: const Text(
                    '▼',
                    style: TextStyle(
                      fontSize: 9,
                      color: Flutter95.black,
                      decoration: TextDecoration.none,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Classic recessed Windows 95 bottom status bar with multiple sunken panes.
class Win95StatusBar extends StatelessWidget {
  const Win95StatusBar({
    super.key,
    required this.leftText,
    required this.rightText,
    this.middleText,
  });

  final String leftText;
  final String? middleText;
  final String rightText;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      top: false,
      child: Container(
        color: Flutter95.background,
        padding: const EdgeInsets.fromLTRB(10, 2, 10, 6),
        child: Row(
          children: [
            Expanded(
              child: _StatusPane(text: leftText),
            ),
            if (middleText != null && middleText!.isNotEmpty) ...[
              const SizedBox(width: 3),
              _StatusPane(text: middleText!),
            ],
            const SizedBox(width: 3),
            _StatusPane(text: rightText, showGrip: true),
          ],
        ),
      ),
    );
  }
}

class _StatusPane extends StatelessWidget {
  const _StatusPane({
    required this.text,
    this.showGrip = false,
  });

  final String text;
  final bool showGrip;

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        color: Flutter95.background,
        border: Border(
          top: BorderSide(color: Flutter95.grays[3], width: 1),
          left: BorderSide(color: Flutter95.grays[3], width: 1),
          right: const BorderSide(color: Flutter95.white, width: 1),
          bottom: const BorderSide(color: Flutter95.white, width: 1),
        ),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: Text(
              text,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Flutter95.textStyle.copyWith(fontSize: 11),
            ),
          ),
          if (showGrip) ...[
            const SizedBox(width: 6),
            const CustomPaint(
              size: Size(10, 10),
              painter: _ResizeGripPainter(),
            ),
          ],
        ],
      ),
    );
  }
}

class _ResizeGripPainter extends CustomPainter {
  const _ResizeGripPainter();

  @override
  void paint(Canvas canvas, Size size) {
    final dark = Paint()..color = Flutter95.grays[3];
    final light = Paint()..color = Flutter95.white;
    for (final offset in [2.0, 5.0, 8.0]) {
      canvas.drawLine(
        Offset(size.width - offset, size.height),
        Offset(size.width, size.height - offset),
        dark,
      );
      canvas.drawLine(
        Offset(size.width - offset + 1, size.height),
        Offset(size.width, size.height - offset + 1),
        light,
      );
    }
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

/// Reusable modal Windows 95 dialog window frame.
class Win95DialogFrame extends StatelessWidget {
  const Win95DialogFrame({
    super.key,
    required this.title,
    required this.body,
    this.icon = Win95IconKind.paint,
  });

  final String title;
  final Widget body;
  final Win95IconKind icon;

  @override
  Widget build(BuildContext context) {
    return Dialog(
      backgroundColor: Colors.transparent,
      elevation: 0,
      insetPadding: const EdgeInsets.symmetric(horizontal: 18, vertical: 24),
      child: Elevation95(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Padding(
              padding: const EdgeInsets.only(top: 2, left: 2, right: 2),
              child: Container(
                height: 28,
                decoration: const BoxDecoration(
                  gradient: LinearGradient(
                    colors: [Flutter95.headerDark, Flutter95.headerLight],
                  ),
                ),
                child: Row(
                  children: [
                    const SizedBox(width: 6),
                    Win95PixelIcon(kind: icon, size: 16),
                    const SizedBox(width: 6),
                    Expanded(
                      child: Text(
                        title,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: Flutter95.headerTextStyle.copyWith(fontSize: 13),
                      ),
                    ),
                    CloseButton95(
                      onPressed: (ctx) => Navigator.of(ctx).pop(),
                    ),
                    const SizedBox(width: 3),
                  ],
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.all(10),
              child: body,
            ),
          ],
        ),
      ),
    );
  }
}

enum Win95IconKind { paint, nfc, ok, error, warning }

/// Crisp retro Win95 icons (authentic MS Paint asset + pixel-grid status badges).
class Win95PixelIcon extends StatelessWidget {
  const Win95PixelIcon({
    super.key,
    required this.kind,
    this.size = 16,
  });

  final Win95IconKind kind;
  final double size;

  @override
  Widget build(BuildContext context) {
    if (kind == Win95IconKind.paint) {
      return Image.asset(
        'assets/icons/paint_win95_32.png',
        width: size,
        height: size,
        filterQuality: FilterQuality.none,
      );
    }
    return CustomPaint(
      size: Size.square(size),
      painter: _PixelIconPainter(kind),
    );
  }
}

class _PixelIconPainter extends CustomPainter {
  const _PixelIconPainter(this.kind);

  final Win95IconKind kind;

  @override
  void paint(Canvas canvas, Size size) {
    final unit = size.width / 16.0;
    void px(int x, int y, Color color, [int w = 1, int h = 1]) {
      canvas.drawRect(
        Rect.fromLTWH(x * unit, y * unit, w * unit, h * unit),
        Paint()..color = color,
      );
    }

    switch (kind) {
      case Win95IconKind.paint:
        break;

      case Win95IconKind.nfc:
        // Navy rounded square with crisp radio waves
        px(1, 1, const Color(0xFF000080), 14, 14);
        px(2, 2, const Color(0xFF008080), 12, 12);
        // Waves
        px(4, 7, const Color(0xFFFFFFFF), 2, 2);
        px(7, 5, const Color(0xFFFFFFFF), 1, 6);
        px(9, 4, const Color(0xFFFFFF00), 1, 8);
        px(11, 3, const Color(0xFFFFFFFF), 1, 10);

      case Win95IconKind.ok:
        px(2, 2, const Color(0xFF008000), 12, 12);
        px(1, 3, const Color(0xFF008000), 14, 10);
        px(3, 1, const Color(0xFF008000), 10, 14);
        // Checkmark
        px(4, 8, const Color(0xFFFFFFFF), 2, 2);
        px(6, 10, const Color(0xFFFFFFFF), 2, 2);
        px(8, 8, const Color(0xFFFFFFFF), 2, 2);
        px(10, 6, const Color(0xFFFFFFFF), 2, 2);
        px(11, 5, const Color(0xFFFFFFFF), 1, 2);

      case Win95IconKind.error:
        px(2, 2, const Color(0xFFC00000), 12, 12);
        px(1, 3, const Color(0xFFC00000), 14, 10);
        px(3, 1, const Color(0xFFC00000), 10, 14);
        // White X
        for (int i = 0; i < 6; i++) {
          px(5 + i, 5 + i, const Color(0xFFFFFFFF), 1, 1);
          px(10 - i, 5 + i, const Color(0xFFFFFFFF), 1, 1);
        }

      case Win95IconKind.warning:
        // Yellow triangle
        for (int row = 0; row < 12; row++) {
          final half = (row * 6) ~/ 11;
          px(7 - half, 2 + row, const Color(0xFF000000), (half * 2) + 2, 1);
          if (row > 1 && row < 11) {
            px(
              8 - half,
              2 + row,
              const Color(0xFFFFFF00),
              math.max(1, (half * 2)),
              1,
            );
          }
        }
        px(7, 6, const Color(0xFF000000), 2, 4);
        px(7, 11, const Color(0xFF000000), 2, 1);
    }
  }

  @override
  bool shouldRepaint(covariant _PixelIconPainter oldDelegate) =>
      oldDelegate.kind != kind;
}
