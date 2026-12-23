import { describe, expect, it } from 'vitest'
import { parseIpc2581, parseXmlLite } from '../ipc2581'

const SAMPLE_XML = `<?xml version="1.0" encoding="UTF-8"?>
<IPC-2581 revision="B" xmlns="http://webstds.ipc.org/2581">
  <Content roleRef="Owner">
    <LayerRef name="TOP"/>
    <LayerRef name="BOTTOM"/>
    <LayerRef name="DRILL_1-2"/>
    <DictionaryColor>
      <EntryColor id="COLOR_TOP"><Color r="0" g="0" b="255"/></EntryColor>
      <EntryColor id="COLOR_BOTTOM"><Color r="255" g="0" b="0"/></EntryColor>
    </DictionaryColor>
    <DictionaryStandard units="MILLIMETER">
      <EntryStandard id="CIRCLE_1"><Circle diameter="0.600"><FillDescRef id="SOLID"/></Circle></EntryStandard>
      <EntryStandard id="RECT_1"><RectCenter width="1.000" height="0.500"><FillDescRef id="SOLID"/></RectCenter></EntryStandard>
    </DictionaryStandard>
  </Content>
  <Ecad name="Design">
    <CadHeader units="MILLIMETER"/>
    <CadData>
      <Layer name="TOP" layerFunction="CONDUCTOR" side="TOP" polarity="POSITIVE"/>
      <Layer name="BOTTOM" layerFunction="CONDUCTOR" side="BOTTOM" polarity="POSITIVE"/>
      <Layer name="DRILL_1-2" layerFunction="DRILL" side="ALL" polarity="POSITIVE"/>
      <Step name="demo">
        <Datum x="0" y="0"/>
        <Profile>
          <Polygon>
            <PolyBegin x="0" y="0"/>
            <PolyStepSegment x="10" y="0"/>
            <PolyStepSegment x="10" y="5"/>
            <PolyStepSegment x="0" y="5"/>
            <PolyStepSegment x="0" y="0"/>
          </Polygon>
        </Profile>
        <PadStackDef name="VIA">
          <PadstackHoleDef name="PH1" diameter="0.300" platingStatus="PLATED" x="0" y="0"/>
          <PadstackPadDef layerRef="TOP" padUse="REGULAR">
            <Location x="0" y="0"/><StandardPrimitiveRef id="CIRCLE_1"/>
          </PadstackPadDef>
          <PadstackPadDef layerRef="BOTTOM" padUse="REGULAR">
            <Location x="0" y="0"/><StandardPrimitiveRef id="CIRCLE_1"/>
          </PadstackPadDef>
        </PadStackDef>
        <Package name="R0603">
          <Outline>
            <Polygon>
              <PolyBegin x="-1" y="-0.5"/>
              <PolyStepSegment x="1" y="-0.5"/>
              <PolyStepSegment x="1" y="0.5"/>
              <PolyStepSegment x="-1" y="0.5"/>
              <PolyStepSegment x="-1" y="-0.5"/>
            </Polygon>
          </Outline>
          <LandPattern>
            <Pad padstackDefRef="RECT_PAD">
              <Location x="-0.75" y="0"/><StandardPrimitiveRef id="RECT_1"/><PinRef pin="1"/>
            </Pad>
            <Pad padstackDefRef="RECT_PAD">
              <Location x="0.75" y="0"/><StandardPrimitiveRef id="RECT_1"/><PinRef pin="2"/>
            </Pad>
          </LandPattern>
        </Package>
        <Component refDes="R1" packageRef="R0603" part="RES-10K" layerRef="TOP" mountSide="TOP">
          <Xform rotation="0"/><Location x="5" y="2.5"/>
        </Component>
        <Component refDes="R2" packageRef="R0603" part="RES-4.7K" layerRef="BOTTOM" mountSide="BOTTOM">
          <Xform rotation="90" mirror="true"/><Location x="8" y="1"/>
        </Component>
        <LogicalNet name="VCC">
          <PinRef componentRef="R1" pin="1"/>
          <PinRef componentRef="R2" pin="1"/>
        </LogicalNet>
        <LogicalNet name="GND">
          <PinRef componentRef="R1" pin="2"/>
          <PinRef componentRef="R2" pin="2"/>
        </LogicalNet>
        <LayerFeature layerRef="TOP">
          <Set net="VCC" componentRef="R1">
            <ColorRef id="COLOR_TOP"/>
            <Features>
              <Location x="0" y="0"/>
              <Polyline>
                <PolyBegin x="0" y="0"/>
                <PolyStepSegment x="5" y="0"/>
                <PolyStepSegment x="5" y="2.5"/>
                <LineDesc lineEnd="ROUND" lineWidth="0.200"/>
              </Polyline>
            </Features>
          </Set>
          <Set net="VCC">
            <Pad padstackDefRef="VIA">
              <Location x="5" y="2.5"/>
            </Pad>
          </Set>
          <Set net="GND">
            <Features>
              <Line startX="0" startY="5" endX="5" endY="5">
                <LineDesc lineEnd="ROUND" lineWidth="0.100"/>
              </Line>
              <Polygon>
                <PolyBegin x="1" y="1"/>
                <PolyStepSegment x="2" y="1"/>
                <PolyStepSegment x="2" y="2"/>
                <PolyStepSegment x="1" y="2"/>
                <PolyStepSegment x="1" y="1"/>
              </Polygon>
            </Features>
          </Set>
          <Set net="VCC">
            <Features>
              <Arc startX="8" startY="1" endX="8" endY="3" centerX="8" centerY="2" clockwise="false">
                <LineDesc lineEnd="ROUND" lineWidth="0.100"/>
              </Arc>
            </Features>
          </Set>
        </LayerFeature>
        <LayerFeature layerRef="DRILL_1-2">
          <Set net="VCC">
            <Hole name="H1" diameter="0.300" platingStatus="VIA" x="5" y="2.5"/>
          </Set>
        </LayerFeature>
        <LayerFeature layerRef="BOTTOM">
          <Set net="GND">
            <Features>
              <Polyline>
                <PolyBegin x="0" y="4"/>
                <PolyStepSegment x="3" y="4"/>
                <LineDesc lineEnd="ROUND" lineWidth="0.200"/>
              </Polyline>
            </Features>
          </Set>
        </LayerFeature>
      </Step>
    </CadData>
  </Ecad>
</IPC-2581>`

describe('IPC-2581 XML 解析', () => {
  it('解析带前缀的标签与实体，不依赖 DOM', () => {
    const root = parseXmlLite('<ns0:IPC-2581 revision="B"><ns0:Content><ns0:Layer name="TOP &amp; A"/></ns0:Content></ns0:IPC-2581>')
    expect(root.name).toBe('IPC-2581')
    expect(root.children[0].name).toBe('Content')
    expect(root.children[0].children[0].attrs.name).toBe('TOP & A')
  })

  it('把板框、铜层图元、焊盘、钻孔、器件和网络解析成可渲染模型', () => {
    const model = parseIpc2581(SAMPLE_XML)

    expect(model.revision).toBe('B')
    expect(model.units).toBe('MILLIMETER')
    expect(model.unitToMm).toBe(1)
    expect(model.boardBounds.minX).toBeCloseTo(0)
    expect(model.boardBounds.maxX).toBeCloseTo(10)
    expect(model.boardBounds.minY).toBeCloseTo(0)
    expect(model.boardBounds.maxY).toBeCloseTo(5)
    expect(model.boardBounds.width).toBeCloseTo(10)
    expect(model.boardBounds.height).toBeCloseTo(5)
    // 整体包围盒包含伸出板边的器件焊盘，用于适配视图
    expect(model.bounds.minY).toBeLessThan(0)

    const names = model.layers.map((l) => l.name)
    expect(names).toEqual(['TOP', 'BOTTOM', 'DRILL_1-2'])
    const top = model.layers.find((l) => l.name === 'TOP')
    const bottom = model.layers.find((l) => l.name === 'BOTTOM')
    const drill = model.layers.find((l) => l.name === 'DRILL_1-2')
    expect(top.color).toBe('rgb(0,0,255)')
    expect(bottom.color).toBe('rgb(255,0,0)')

    // 走线按 net 标记
    const vccTrack = top.primitives.find((p) => p.kind === 'line' && p.net === 'VCC' && p.pts.length === 3)
    expect(vccTrack).toBeTruthy()
    expect(vccTrack.width).toBeCloseTo(0.2)
    // 圆弧被展开成多段折线
    const arc = top.primitives.find((p) => p.kind === 'line' && p.net === 'VCC' && p.pts.length > 3)
    expect(arc).toBeTruthy()
    // 铜皮多边形
    expect(top.primitives.some((p) => p.kind === 'poly' && p.net === 'GND')).toBe(true)
    // PadstackDef → 焊盘圆
    expect(top.primitives.some((p) => p.kind === 'circle' && p.net === 'VCC' && Math.abs(p.r - 0.3) < 1e-6)).toBe(true)
    // 器件焊盘：R1 pin1 属于 VCC，pin2 属于 GND
    expect(top.primitives.some((p) => p.comp === 'R1' && p.net === 'VCC')).toBe(true)
    expect(top.primitives.some((p) => p.comp === 'R1' && p.net === 'GND')).toBe(true)
    // 底层器件焊盘落到 BOTTOM 层
    expect(bottom.primitives.some((p) => p.comp === 'R2')).toBe(true)
    // 钻孔
    expect(drill.primitives.length).toBe(1)
    expect(drill.primitives[0].isHole).toBe(true)
    expect(drill.primitives[0].r).toBeCloseTo(0.15)

    // 器件外框变换：R1 在 (5, 2.5)，外框 x [4,6] y [2,3]
    expect(model.components.map((c) => c.refDes)).toEqual(['R1', 'R2'])
    const r1 = model.components.find((c) => c.refDes === 'R1')
    expect(r1.part).toBe('RES-10K')
    expect(r1.outlines.length).toBe(1)
    expect(r1.bbox.minX).toBeCloseTo(4)
    expect(r1.bbox.maxX).toBeCloseTo(6)
    expect(r1.bbox.minY).toBeCloseTo(2)
    expect(r1.bbox.maxY).toBeCloseTo(3)
    // 旋转 90° 后长边转到 Y 方向
    const r2 = model.components.find((c) => c.refDes === 'R2')
    expect(r2.rotation).toBe(90)
    expect(r2.mirror).toBe(true)
    expect(r2.bbox.maxY - r2.bbox.minY).toBeCloseTo(2)

    expect(model.nets.map((n) => n.name).sort()).toEqual(['GND', 'VCC'])
    expect(model.nets.find((n) => n.name === 'VCC').pinCount).toBe(2)

    expect(model.stats.layerCount).toBe(3)
    expect(model.stats.componentCount).toBe(2)
    expect(model.stats.netCount).toBe(2)
    expect(model.stats.drillCount).toBe(1)
    expect(model.stats.skipped).toEqual({})
  })

  it('按 CadHeader 单位换算板框毫米尺寸', () => {
    const inchXml = SAMPLE_XML
      .replace('<CadHeader units="MILLIMETER"/>', '<CadHeader units="INCH"/>')
      .replace('<DictionaryStandard units="MILLIMETER">', '<DictionaryStandard units="INCH">')
    const model = parseIpc2581(inchXml)
    expect(model.units).toBe('INCH')
    expect(model.boardBounds.width).toBeCloseTo(10)
    expect(model.boardBounds.widthMm).toBeCloseTo(254)
    expect(model.boardBounds.heightMm).toBeCloseTo(127)
  })

  it('拒绝非 IPC-2581 内容，并保留未识别图元的告警', () => {
    expect(() => parseIpc2581('<design><foo/></design>')).toThrow(/IPC-2581/)
    expect(() => parseIpc2581('')).toThrow()
    const withUnknown = SAMPLE_XML.replace(
      '<Arc startX="8"',
      '<Text x="1" y="1">hello</Text><Arc startX="8"')
    const model = parseIpc2581(withUnknown)
    expect(model.stats.skipped.Text).toBe(1)
  })
})
