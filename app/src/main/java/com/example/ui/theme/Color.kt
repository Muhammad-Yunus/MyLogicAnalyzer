package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Core cool dark slate-gray matte palette (sampled directly from reference mockup)
val BackgroundCharcoal = Color(0xFF1E2228)     // App background, header & control bezels (#1E2126–#1E2329)
val BackgroundRecessed = Color(0xFF16191F)     // Recessed waveform plot & subtle decoder body contrast
val SurfaceSlate = Color(0xFF252A32)           // Elevated cards, packet rows, pills, secondary buttons (#262A33)
val SurfaceSlateElevated = Color(0xFF2D333D)   // Dropdowns, inactive chips, raised controls
val SurfacePacketSelected = Color(0xFF2C2729)  // Subtle warm-tinted slate fill for active coral-bordered packet
val SurfaceSunken = Color(0xFF15181E)          // Overview mini-map & waveform plot well (#16191E)
val SurfaceBottomBar = Color(0xFF1E2329)       // Bottom navigation bar (#1E2329)

// Strokes & Grid lines
val BorderStroke = Color(0xFF383F4B)           // Crisp cool slate hairline card borders
val BorderSubtle = Color(0xFF2E343E)           // Soft internal dividers & header separator
val GridLineMajor = Color(0xFF2B313B)          // Waveform major vertical divisions
val GridLineMinor = Color(0xFF20252E)          // Waveform minor subdivisions

// Primary Coral-Orange Accent
val CoralStart = Color(0xFFFF6B4A)
val CoralEnd = Color(0xFFEC5335)
val CoralPrimary = Color(0xFFFA633C)
val CoralTintBg = Color(0x28FA633C)
val CoralBadgeBorder = Color(0xAAFA633C)
val CoralGlowOuter = Color(0x4FFA633C)

// Text Hierarchy
val TextPrimary = Color(0xFFF3F4F6)
val TextSecondary = Color(0xFF9EA5B2)
val TextMuted = Color(0xFF747C8B)

// Status Colors
val StopRed = Color(0xFFFF5252)
val AutoGreen = Color(0xFF4ADE80)
val BatteryFill = Color(0xFFA6ADBA)

// Channel Semantic Colors
val ChannelCyan = Color(0xFF38BDF8)     // GP2 (SCL)
val ChannelAmber = Color(0xFFFACC15)    // GP3 (SDA)
val ChannelMagenta = Color(0xFFEC4899)  // GP4 (UART RX)
val ChannelGreen = Color(0xFF4ADE80)    // GP5 (SPI SCK)
val ChannelPurple = Color(0xFF818CF8)   // GP6 (SPI MOSI)

// Additional RP2350 channels palette for extended config
val ChannelTeal = Color(0xFF2DD4BF)
val ChannelOrange = Color(0xFFFB923C)
val ChannelRose = Color(0xFFFB7185)

// Decoder Pill Tints
val PillCyanBg = Color(0x2638BDF8)
val PillCyanBorder = Color(0xA638BDF8)
val PillAmberBg = Color(0x26FACC15)
val PillAmberBorder = Color(0xA6FACC15)
val PillMagentaBg = Color(0x26EC4899)
val PillMagentaBorder = Color(0xA6EC4899)
val PillGreenBg = Color(0x264ADE80)
val PillGreenBorder = Color(0xA64ADE80)
val PillSlateBg = Color(0xFF262C35)
val PillSlateBorder = Color(0xFF434B59)
