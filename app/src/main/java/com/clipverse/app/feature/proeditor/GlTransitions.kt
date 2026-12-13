package com.clipverse.app.feature.proeditor

/*
 * 480 extra transitions from the open GL Transitions collection (gl-transitions.com, MIT; authors in assets/trans/LICENSES.txt).
 * Each is a small GPU program: assets/trans/HEAD.glsl + assets/trans/<id>.glsl + assets/trans/TAIL.glsl, picture of it in
 * assets/trans/thumbs/<id>.webp. A clip's transition number: 1..15 = ClipVerse's own (transitionNames), BASE + i = ids[i].
 * The number is saved in projects, so NEVER reorder or remove ids: only add new ones at the end.
 */
object GlTransitions {
    const val BASE = 1000

    val ids: List<String> = listOf(
        "Accordion", "AccretionDisk", "AirShow", "Alike", "Anaglyph", "Anodize", "ApertureWipe", "Arcing", "ArrowWipe", "Ascii", "Atom",
        "BadBytes", "BandWipe", "BeadUp", "BentRays", "BillowWipe", "Bite", "BlackLight", "Bleach", "BlockCover", "BlockSlide",
        "BloomDissolve", "Blossom", "Blueprint", "BokehDissolve", "BookFlip", "Bottleneck", "Bounce", "BowTie", "BowTieHorizontal",
        "BoxClose", "Braid", "BrickCollapse", "BrushWipe", "Buffering", "Bullseyes", "BurnThrough", "ButterflyFlight",
        "ButterflyWaveScrawler", "CameraShake", "Captcha", "CardDeal", "CardStunt", "CardSwipe", "CellDissolve", "Centrifuge", "Champagne",
        "CheckerWave", "Chessboard", "Choppy", "Chrysanthemum", "CircleBurst", "CircleIris", "CircleOpen", "CirclePacking", "Clapperboard",
        "Cleave", "ClockWipe", "Clothesline", "CloudBanks", "CloudDive", "Coalesce", "CodeRain", "CoinSettle", "ColorCoords",
        "ColorDistance", "ColorFields", "ColorPanelWipe", "ColorPhase", "ColorPowder", "ColorWrap", "Comb", "ComicPanels", "Condensation",
        "CorePunch", "CornerPin", "Crankshaft", "Craze", "CrazyParametricFun", "CrossProcess", "CrossWarp", "CrossZoom", "Crosshatch",
        "Crumple", "CryoJets", "Cube", "CubistSplit", "Curdle", "CurtainRise", "Curtains", "CurvedWipe", "CylinderRoll", "Cymatics",
        "DamBreak", "DarkAdapt", "DefocusBlur", "Deinterleave", "Denoise", "DiamondWipe", "DiffuseDissolve", "Directional",
        "DirectionalEased", "DirectionalScaled", "DirectionalWarp", "DirectionalWipe", "DiscCascade", "Disintegrate", "DitherDissolve",
        "DominoFall", "Donut", "DoomMelt", "Doorway", "DotMatrix", "Downburst", "Drape", "Dreamy", "DreamyZoom", "Drench", "DropHop",
        "Dunk", "DuotoneFade", "EchoSlide", "EdgeGlow", "EmptySlot", "EqualizerWipe", "EuclidSquares", "EyeBlink", "FacetedGlass", "Fade",
        "FadeColor", "FadeGrayscale", "Faint", "FallOver", "FalseReflection", "FieldReversal", "Filament", "FilmBurn", "FilmDissolve",
        "FilmLeader", "FilmStrip", "Fisheye", "FiveTriangles", "FlameJets", "FlameWipe", "FlashFade", "FlowDissolve", "FlowerWipe",
        "Flutter", "FlyEye", "FoilBalloon", "Fold", "FoldedInk", "ForceField", "FrostWipe", "FullHouse", "Funnel", "FurShake",
        "GalacticYear", "Gallery", "Gape", "GeometricCollage", "GlassRelief", "Gliders", "GlintDissolve", "GlitchBands", "GlitchDisplace",
        "GlitchFlicker", "GlitchMemories", "GlitterDissolve", "Globe", "GlowDissolve", "GoldenAngle", "GoldenHour", "GoldenSpiral",
        "GooeyWipe", "GravityLens", "GreaseSpots", "GridFlip", "Grisaille", "Halftone", "HandPlane", "HandPrints", "Headlong", "HeartWipe",
        "HeatHaze", "HeatShrink", "HerringboneFold", "Hexagonalize", "Highlighter", "HilbertWipe", "HingedSquares", "Hologram",
        "HoneyDrip", "Honeycomb", "HoneycombFill", "HorizontalClose", "HorizontalHold", "HorizontalOpen", "HsvFade", "HueDepth",
        "HyperbolicMosaic", "IceFerns", "ImpactFrames", "Inchworm", "InkBleed", "InsetWipe", "InsideCube", "InterlaceWipe",
        "InvertedPageCurl", "IrisFold", "Jackhammer", "JacobsLadder", "JacquardWeave", "JetStreams", "Kaleidoscope", "KeyholeWipe",
        "KickSnare", "KineticStripes", "Kite", "Knead", "Kolam", "Ladle", "LaserClean", "LavaLamp", "LayoutGrid", "LeafWipe", "LedWall",
        "LeftRight", "LensFlare", "LensPush", "LensWipe", "Lichen", "LichtenbergBurn", "LightRays", "LightStreaks", "LightWipe",
        "LightningFlash", "LightningRift", "LineFeed", "Linkup", "LiquidFill", "LissajousTiles", "LuminanceMelt", "Luminol",
        "MarblingDissolve", "MeltedCrayons", "Merger", "MicroBrickCascade", "Minesweeper", "MoireWipe", "Morph", "Mosaic", "MotionDrift",
        "MultiplyBlend", "Multitude", "NailPolish", "Nightfall", "NoiseDissolve", "OffsetPrint", "Oscilloscope", "OutlineCrumble",
        "OutlineFill", "OutlineTear", "Overexposure", "PaintBucket", "PaintDissolve", "PaperFold", "PaperLayers", "PaperPlane",
        "PaperTear", "ParallaxPush", "ParallaxSlices", "PenroseWipe", "Perforate", "PerlinDissolve", "PetalGust", "PhotoDevelop",
        "Photocopy", "Physarum", "PinchLift", "Pinwheel", "PixelStretch", "Pixelize", "PlasmaDissolve", "PlasmaGlobe", "PlusWipe",
        "PointCharges", "Pointillism", "PolkaDotsCurtain", "PopIn", "PosterPaste", "Pound", "PowerKaleido", "PrimaryLights", "Primitives",
        "Prisms", "ProgressiveLoad", "ProjectorThrow", "Pupil", "Puzzle", "PuzzleCube", "QuadTurn", "QuadtreeBlocks", "Quicksilver",
        "RadarSweep", "RadialWipe", "RainPuddle", "RandomSquares", "Reassemble", "Rebound", "Recast", "RectangleCover", "RectangleIris",
        "ReededGlass", "Reflow", "Refraction", "Resurface", "Revolve", "RibbonTwist", "RingSpin", "RingsWipe", "Ripple", "Rolls",
        "RotateScaleFade", "RotateScaleVanish", "RoughToFine", "Runway", "SandDrift", "SandThrough", "Sandblast", "SawtoothWipe",
        "ScratchOff", "ScreenPrintWipe", "SequinStroke", "ShadowPlay", "Shatter", "Shoal", "Shockwave", "ShoreWash", "Shred",
        "ShutterWipe", "Simmer", "SimpleFlip", "SimpleZoom", "SimpleZoomOut", "SketchDissolve", "SkiTracks", "SkyLanterns", "SlashSplit",
        "SlideAwayRight", "SlideProjector", "Slides", "SlidingGrid", "Slipstream", "SlitScan", "SlitStretch", "SlitThread", "SlotReels",
        "SmokeDissolve", "SnakeBlockWipe", "Snap", "Snapshot", "SnowballFight", "Snowflake", "Soak", "SoapDrop", "SoapFilm", "Somersault",
        "SourceSink", "SparkCurtain", "Sparkler", "SpectralTrails", "Spectrum", "SpeedLines", "Sphere", "SpinningTop", "SpiralBlockWipe",
        "SpiralLines", "SpiralWipe", "SplatterWipe", "SplitDiopter", "SplitFlap", "SplitSlideInHorizontal", "SplitSlideInOutHorizontal",
        "SplitSlideInOutVertical", "SplitSlideInVertical", "SplitSlideOutHorizontal", "SplitSlideOutVertical", "SpotlightWipe",
        "SquaresWipe", "Squeeze", "StarTrails", "StarWipe", "StaticFade", "StaticWipe", "Steamroll", "StereoViewer", "StickySplit",
        "StippleDissolve", "StopMotion", "Stratify", "Streamgraph", "StretchSlide", "StripDatamoshGlitch", "StrobeToss", "Subdivide",
        "SunDisc", "Supergraphic", "Swap", "Swell", "Swim", "Swirl", "Tableau", "TangentMotionBlur", "ThreeInks", "TidalBands", "TigerEye",
        "TileBlast", "TileConveyor", "TileRings", "TileShuffle", "TilesWave", "Tinsel", "Toggles", "TonalHills", "ToneBurst", "TopBottom",
        "Torsion", "Treemap", "TriangleFlip", "TripleMatch", "TruchetWipe", "Tumble", "Tunnel", "TvLostSignal", "TvRoll", "TvStatic",
        "TvTurnOff", "TwinDragons", "Umbrella", "Unbox", "Undercover", "Undulate", "UndulatingBurnOut", "Unstack", "Unstir", "Vaporize",
        "Venn", "VerticalClose", "VerticalOpen", "VhsTracking", "Viewfinder", "ViscousFingers", "Vortex", "WarpSpeed", "WaterDrop",
        "WaterWindow", "WatercolorDissolve", "WaterfallWipe", "WaveTessellate", "WaveWipe", "WedgeWipe", "WhipPan", "WhipSpin", "WhipTilt",
        "Whirl", "Whirlwind", "Whittle", "Wind", "WindowBlinds", "WindowSlices", "Woodcut", "Wormhole", "Wrench", "XorSquares", "XorWipe",
        "ZoomInCircles", "ZoomInOut", "ZoomWipeLeft", "ZoomWipeRight"
    )

    /** CapCut-style tabs of the transition panel (Trending is shown first, built in TransitionUi). */
    val tabs: List<Pair<String, List<String>>> = listOf(
        "Basic" to listOf(
            "Bounce", "CellDissolve", "CrossZoom", "DefocusBlur", "DiffuseDissolve", "Directional", "DirectionalEased",
            "DirectionalScaled", "Dreamy", "DreamyZoom", "DuotoneFade", "EchoSlide", "Fade", "FadeColor", "FadeGrayscale", "FilmDissolve",
            "FlowDissolve", "HsvFade", "LeftRight", "MarblingDissolve", "NoiseDissolve", "PaintDissolve", "ParallaxPush", "PerlinDissolve",
            "PlasmaDissolve", "PopIn", "Rebound", "RotateScaleFade", "RotateScaleVanish", "SimpleZoom", "SimpleZoomOut", "SketchDissolve",
            "SlideAwayRight", "SlideProjector", "Slides", "SlitStretch", "SmokeDissolve", "Squeeze", "StippleDissolve", "StretchSlide",
            "Swap", "Swell", "TangentMotionBlur", "TopBottom", "WhipPan", "WhipSpin", "WhipTilt", "ZoomInOut"
        ),
        "Light" to listOf(
            "BentRays", "BlackLight", "BloomDissolve", "BokehDissolve", "BurnThrough", "Champagne", "EdgeGlow", "FilmBurn", "FlameJets",
            "FlameWipe", "FlashFade", "GlintDissolve", "GlitterDissolve", "GlowDissolve", "GoldenAngle", "GoldenHour", "GoldenSpiral",
            "Hologram", "LensFlare", "LichtenbergBurn", "LightRays", "LightStreaks", "LightWipe", "LightningFlash", "LightningRift",
            "LuminanceMelt", "Luminol", "Overexposure", "PrimaryLights", "SequinStroke", "SkyLanterns", "SparkCurtain", "Sparkler",
            "StarTrails", "SunDisc", "Tinsel", "UndulatingBurnOut"
        ),
        "Glitch" to listOf(
            "Anaglyph", "Ascii", "BadBytes", "Buffering", "Captcha", "CodeRain", "DitherDissolve", "DotMatrix", "GlitchBands",
            "GlitchDisplace", "GlitchFlicker", "GlitchMemories", "HorizontalHold", "InterlaceWipe", "KineticStripes", "LedWall", "Mosaic",
            "PixelStretch", "Pixelize", "SlitScan", "StaticFade", "StaticWipe", "StripDatamoshGlitch", "TvLostSignal", "TvRoll",
            "TvStatic", "TvTurnOff", "VhsTracking"
        ),
        "Mask" to listOf(
            "ApertureWipe", "ArrowWipe", "BandWipe", "BillowWipe", "BlockCover", "BlockSlide", "BoxClose", "BrushWipe", "Bullseyes",
            "CheckerWave", "Chessboard", "CircleBurst", "CircleIris", "CircleOpen", "CirclePacking", "ClockWipe", "ColorPanelWipe",
            "CubistSplit", "CurtainRise", "Curtains", "CurvedWipe", "DiamondWipe", "DirectionalWipe", "Doorway", "EqualizerWipe",
            "EuclidSquares", "EyeBlink", "FlowerWipe", "FlyEye", "FrostWipe", "GooeyWipe", "HeartWipe", "Hexagonalize", "HilbertWipe",
            "Honeycomb", "HoneycombFill", "HorizontalClose", "HorizontalOpen", "HyperbolicMosaic", "InsetWipe", "KeyholeWipe",
            "LayoutGrid", "LeafWipe", "LensWipe", "LissajousTiles", "MoireWipe", "ParallaxSlices", "PenroseWipe", "PlusWipe",
            "PolkaDotsCurtain", "Puzzle", "QuadtreeBlocks", "RadialWipe", "RandomSquares", "RectangleCover", "RectangleIris", "RingsWipe",
            "SawtoothWipe", "ScreenPrintWipe", "ShutterWipe", "SlashSplit", "SlidingGrid", "SnakeBlockWipe", "SpiralBlockWipe",
            "SpiralLines", "SpiralWipe", "SplatterWipe", "SplitDiopter", "SplitFlap", "SplitSlideInHorizontal",
            "SplitSlideInOutHorizontal", "SplitSlideInOutVertical", "SplitSlideInVertical", "SplitSlideOutHorizontal",
            "SplitSlideOutVertical", "SpotlightWipe", "SquaresWipe", "StarWipe", "StickySplit", "TigerEye", "TileBlast", "TileConveyor",
            "TileRings", "TileShuffle", "TilesWave", "TruchetWipe", "Venn", "VerticalClose", "VerticalOpen", "WaterWindow",
            "WaterfallWipe", "WaveWipe", "WedgeWipe", "WindowBlinds", "WindowSlices", "XorSquares", "XorWipe", "ZoomInCircles",
            "ZoomWipeLeft", "ZoomWipeRight"
        ),
        "3D" to listOf(
            "BookFlip", "CardDeal", "CardStunt", "CardSwipe", "Cube", "CylinderRoll", "DominoFall", "FallOver", "Fold", "FoldedInk",
            "Globe", "GridFlip", "HandPlane", "HerringboneFold", "HingedSquares", "InsideCube", "InvertedPageCurl", "IrisFold",
            "PaperFold", "PaperLayers", "PaperPlane", "PaperTear", "PlasmaGlobe", "PuzzleCube", "QuadTurn", "Revolve", "RibbonTwist",
            "RingSpin", "Rolls", "SimpleFlip", "Somersault", "Sphere", "SpinningTop", "TriangleFlip", "Tumble", "Unbox"
        ),
        "Vibration" to listOf(
            "ButterflyWaveScrawler", "CameraShake", "CrossWarp", "DirectionalWarp", "DoomMelt", "DropHop", "Fisheye", "Funnel", "FurShake",
            "GravityLens", "HeatHaze", "HeatShrink", "HoneyDrip", "Jackhammer", "Kaleidoscope", "KickSnare", "LensPush", "LiquidFill",
            "MeltedCrayons", "Morph", "PinchLift", "Pound", "PowerKaleido", "Ripple", "Shockwave", "SoapDrop", "SpeedLines", "Swim",
            "Swirl", "Tunnel", "Undulate", "Vortex", "WarpSpeed", "WaterDrop", "WatercolorDissolve", "WaveTessellate", "Whirl",
            "Whirlwind", "Wind", "Wormhole"
        ),
        "Creative" to listOf(
            "Accordion", "AccretionDisk", "AirShow", "Alike", "Anodize", "Arcing", "Atom", "BeadUp", "Bite", "Bleach", "Blossom",
            "Blueprint", "Bottleneck", "BowTie", "BowTieHorizontal", "Braid", "BrickCollapse", "ButterflyFlight", "Centrifuge", "Choppy",
            "Chrysanthemum", "Clapperboard", "Cleave", "Clothesline", "CloudBanks", "CloudDive", "Coalesce", "CoinSettle", "ColorCoords",
            "ColorDistance", "ColorFields", "ColorPhase", "ColorPowder", "ColorWrap", "Comb", "ComicPanels", "Condensation", "CorePunch",
            "CornerPin", "Crankshaft", "Craze", "CrazyParametricFun", "CrossProcess", "Crosshatch", "Crumple", "CryoJets", "Curdle",
            "Cymatics", "DamBreak", "DarkAdapt", "Deinterleave", "Denoise", "DiscCascade", "Disintegrate", "Donut", "Downburst", "Drape",
            "Drench", "Dunk", "EmptySlot", "FacetedGlass", "Faint", "FalseReflection", "FieldReversal", "Filament", "FilmLeader",
            "FilmStrip", "FiveTriangles", "Flutter", "FoilBalloon", "ForceField", "FullHouse", "GalacticYear", "Gallery", "Gape",
            "GeometricCollage", "GlassRelief", "Gliders", "GreaseSpots", "Grisaille", "Halftone", "HandPrints", "Headlong", "Highlighter",
            "HueDepth", "IceFerns", "ImpactFrames", "Inchworm", "InkBleed", "JacobsLadder", "JacquardWeave", "JetStreams", "Kite", "Knead",
            "Kolam", "Ladle", "LaserClean", "LavaLamp", "Lichen", "LineFeed", "Linkup", "Merger", "MicroBrickCascade", "Minesweeper",
            "MotionDrift", "MultiplyBlend", "Multitude", "NailPolish", "Nightfall", "OffsetPrint", "Oscilloscope", "OutlineCrumble",
            "OutlineFill", "OutlineTear", "PaintBucket", "Perforate", "PetalGust", "PhotoDevelop", "Photocopy", "Physarum", "Pinwheel",
            "PointCharges", "Pointillism", "PosterPaste", "Primitives", "Prisms", "ProgressiveLoad", "ProjectorThrow", "Pupil",
            "Quicksilver", "RadarSweep", "RainPuddle", "Reassemble", "Recast", "ReededGlass", "Reflow", "Refraction", "Resurface",
            "RoughToFine", "Runway", "SandDrift", "SandThrough", "Sandblast", "ScratchOff", "ShadowPlay", "Shatter", "Shoal", "ShoreWash",
            "Shred", "Simmer", "SkiTracks", "Slipstream", "SlitThread", "SlotReels", "Snap", "Snapshot", "SnowballFight", "Snowflake",
            "Soak", "SoapFilm", "SourceSink", "SpectralTrails", "Spectrum", "Steamroll", "StereoViewer", "StopMotion", "Stratify",
            "Streamgraph", "StrobeToss", "Subdivide", "Supergraphic", "Tableau", "ThreeInks", "TidalBands", "Toggles", "TonalHills",
            "ToneBurst", "Torsion", "Treemap", "TripleMatch", "TwinDragons", "Umbrella", "Undercover", "Unstack", "Unstir", "Vaporize",
            "Viewfinder", "ViscousFingers", "Whittle", "Woodcut", "Wrench"
        )
    )

    val trending: List<String> = listOf(
        "CrossZoom", "DreamyZoom", "WhipPan", "Cube", "InvertedPageCurl", "GlitchMemories", "LightRays", "FilmBurn", "CircleOpen", "Swirl",
        "Doorway", "Pixelize", "LensFlare", "HeartWipe", "Ripple", "SimpleZoom", "Morph", "WarpSpeed", "Shatter", "BookFlip", "ZoomInOut",
        "Kaleidoscope", "RotateScaleFade", "Wind"
    )

    private val index: Map<String, Int> = ids.withIndex().associate { it.value to it.index }
    fun kindOf(id: String): Int = index[id]?.let { BASE + it } ?: 0
    fun idOf(kind: Int): String? = if (kind >= BASE) ids.getOrNull(kind - BASE) else null
    fun isGl(kind: Int): Boolean = idOf(kind) != null
}

/** true when [kind] is a real transition (ClipVerse's own or a GL transition). */
fun hasTransition(kind: Int): Boolean = kind in 1..transitionNames.lastIndex || GlTransitions.isGl(kind)

/** The name shown for a transition number. */
fun transitionNameOf(kind: Int): String = GlTransitions.idOf(kind)?.let { ClipAnims.nameOf(it) } ?: transitionNames.getOrElse(kind) { "" }
