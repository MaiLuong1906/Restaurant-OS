import type { PnlReportDto } from '@/services/adminFinancePromoService';

function escapeXml(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '';
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

export function formatPnlLabelVi(label: string): string {
  return label
    .replace(/\s*\(Net Revenue\)/gi, '')
    .replace(/\s*\(COGS\)/gi, '')
    .replace(/\s*\(Labor\s*-\s*FINAL\)/gi, '')
    .replace(/\s*\(Labor\s*-\s*PROVISIONAL\)/gi, ' (Tạm tính)')
    .replace(/\bF&B\b/g, 'nhà hàng')
    .replace(/\bBOM\b/g, 'định lượng')
    .replace(/\bQuỹ Tip\b/g, 'Quỹ thưởng');
}

export function formatPnlStatusVi(status: string): string {
  switch (status.trim().toUpperCase()) {
    case 'BENCHMARK':
      return 'Mốc chuẩn';
    case 'TỐT (DƯỚI TARGET)':
      return 'Tốt (Dưới định mức)';
    default:
      return status.replace(/TARGET/gi, 'định mức');
  }
}

function formatExpenseCategoryVi(category: string): string {
  switch ((category || '').trim().toUpperCase()) {
    case 'RENT':
      return 'Thuê mặt bằng';
    case 'UTILITIES':
      return 'Điện, nước, gas bếp';
    case 'MARKETING':
      return 'Marketing';
    case 'OTHER':
    default:
      return 'Chi phí khác';
  }
}

function getPeriodTitleVi(period: 'month' | 'quarter' | 'year'): string {
  if (period === 'quarter') return 'Quý này';
  if (period === 'year') return 'Năm nay';
  return 'Tháng này';
}

function resolveStatusStyleId(statusVi: string): string {
  const upper = statusVi.toUpperCase();
  if (upper.includes('VƯỢT')) return 'StatusDanger';
  if (upper.includes('TỐT') || upper.includes('TIẾT KIỆM')) return 'StatusGood';
  return 'StatusNeutral';
}

function formatDateTimeVi(date: Date): string {
  const dd = String(date.getDate()).padStart(2, '0');
  const mm = String(date.getMonth() + 1).padStart(2, '0');
  const yyyy = date.getFullYear();
  const hh = String(date.getHours()).padStart(2, '0');
  const min = String(date.getMinutes()).padStart(2, '0');
  return `${dd}/${mm}/${yyyy} ${hh}:${min}`;
}

/**
 * Tạo nội dung file Excel chuẩn SpreadsheetML (.xls) có màu sắc thương hiệu,
 * khung bảng, căn lề, định dạng số VND (#,##0) và đầy đủ 4 phần báo cáo P&L.
 */
export function buildPnlExcelXml(
  report: PnlReportDto,
  period: 'month' | 'quarter' | 'year',
  branchName = 'NHÀ HÀNG PHỐ CỔ',
): string {
  const exportedAt = formatDateTimeVi(new Date());
  const periodTitle = report.periodLabel
    ? `${getPeriodTitleVi(period)} (${report.periodLabel})`
    : getPeriodTitleVi(period);

  const grossMarginPct =
    report.netRevenueVnd > 0
      ? Number(((report.grossProfitVnd / report.netRevenueVnd) * 100).toFixed(1))
      : 0;

  const waterfallRows = (report.waterfall ?? [])
    .map((line, idx) => {
      const labelVi = formatPnlLabelVi(line.label);
      const statusVi = formatPnlStatusVi(line.status);
      const rowBg = idx % 2 === 1 ? 'CellAlt' : 'Cell';
      const numBg = idx % 2 === 1 ? 'NumVndAlt' : 'NumVnd';
      const pctBg = idx % 2 === 1 ? 'NumPctAlt' : 'NumPct';
      const statusStyle = resolveStatusStyleId(statusVi);
      const detailsText = (line.details || '').replace(/\bBOM\b/g, 'Định lượng');

      return `
      <Row ss:Height="22">
        <Cell ss:StyleID="${rowBg}"><Data ss:Type="String">${escapeXml(labelVi)}</Data></Cell>
        <Cell ss:StyleID="${numBg}"><Data ss:Type="Number">${Math.round(line.amountVnd || 0)}</Data></Cell>
        <Cell ss:StyleID="${pctBg}"><Data ss:Type="Number">${(line.percentOfRevenue || 0) / 100}</Data></Cell>
        <Cell ss:StyleID="${pctBg}"><Data ss:Type="Number">${(line.targetPercent || 0) / 100}</Data></Cell>
        <Cell ss:StyleID="${statusStyle}"><Data ss:Type="String">${escapeXml(statusVi)}</Data></Cell>
        <Cell ss:StyleID="${rowBg}"><Data ss:Type="String">${escapeXml(detailsText)}</Data></Cell>
      </Row>`;
    })
    .join('');

  const expenses = report.expenses ?? [];
  const expenseRows =
    expenses.length === 0
      ? `
      <Row ss:Height="22">
        <Cell ss:MergeAcross="5" ss:StyleID="EmptyNote"><Data ss:Type="String">Chưa khai báo chi phí vận hành cố định (thuê mặt bằng, điện nước, marketing...) cho kỳ này.</Data></Cell>
      </Row>`
      : expenses
          .map((exp, idx) => {
            const rowBg = idx % 2 === 1 ? 'CellAlt' : 'Cell';
            const centerBg = idx % 2 === 1 ? 'CellCenterAlt' : 'CellCenter';
            const numBg = idx % 2 === 1 ? 'NumVndAlt' : 'NumVnd';
            return `
      <Row ss:Height="22">
        <Cell ss:StyleID="${centerBg}"><Data ss:Type="Number">${idx + 1}</Data></Cell>
        <Cell ss:StyleID="${centerBg}"><Data ss:Type="String">${escapeXml(exp.periodMonth)}</Data></Cell>
        <Cell ss:StyleID="${rowBg}"><Data ss:Type="String">${escapeXml(formatExpenseCategoryVi(exp.category))}</Data></Cell>
        <Cell ss:StyleID="${rowBg}"><Data ss:Type="String">${escapeXml(exp.title)}</Data></Cell>
        <Cell ss:StyleID="${numBg}"><Data ss:Type="Number">${Math.round(exp.amountVnd || 0)}</Data></Cell>
        <Cell ss:StyleID="${rowBg}"><Data ss:Type="String">${escapeXml(exp.notes || '—')}</Data></Cell>
      </Row>`;
          })
          .join('') +
        `
      <Row ss:Height="24">
        <Cell ss:MergeAcross="3" ss:StyleID="TotalLabel"><Data ss:Type="String">TỔNG CHI PHÍ VẬN HÀNH CỐ ĐỊNH</Data></Cell>
        <Cell ss:StyleID="TotalVnd"><Data ss:Type="Number">${Math.round(report.operatingExpensesVnd || 0)}</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">${expenses.length} khoản chi</Data></Cell>
      </Row>`;

  return `<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
  xmlns:o="urn:schemas-microsoft-com:office:office"
  xmlns:x="urn:schemas-microsoft-com:office:excel"
  xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
  <Styles>
    <Style ss:ID="Default" ss:Name="Normal">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Color="#1C1917"/>
      <Alignment ss:Vertical="Center"/>
    </Style>
    <Style ss:ID="BannerTitle">
      <Font ss:FontName="Calibri" ss:Size="15" ss:Bold="1" ss:Color="#FFFFFF"/>
      <Interior ss:Color="#8C1D24" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
    </Style>
    <Style ss:ID="BannerSub">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Italic="1" ss:Color="#57534E"/>
      <Interior ss:Color="#FFF8F6" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
      </Borders>
    </Style>
    <Style ss:ID="SectionTitle">
      <Font ss:FontName="Calibri" ss:Size="12" ss:Bold="1" ss:Color="#8C1D24"/>
      <Interior ss:Color="#FDECE8" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Left" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
      </Borders>
    </Style>
    <Style ss:ID="TableHeader">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#FFFFFF"/>
      <Interior ss:Color="#44403C" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center" ss:WrapText="1"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#292524"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#292524"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#57534E"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#57534E"/>
      </Borders>
    </Style>
    <Style ss:ID="KpiLabel">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#57534E"/>
      <Interior ss:Color="#FAFAF9" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Left" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="KpiVnd">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#1C1917"/>
      <NumberFormat ss:Format="#,##0 &quot;₫&quot;"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="KpiVndHighlight">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#047857"/>
      <Interior ss:Color="#ECFDF5" ss:Pattern="Solid"/>
      <NumberFormat ss:Format="#,##0 &quot;₫&quot;"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#A7F3D0"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#A7F3D0"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#A7F3D0"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#A7F3D0"/>
      </Borders>
    </Style>
    <Style ss:ID="KpiNum">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#1C1917"/>
      <NumberFormat ss:Format="#,##0"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="KpiPct">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#1C1917"/>
      <NumberFormat ss:Format="0.0%"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="Cell">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#1C1917"/>
      <Alignment ss:Horizontal="Left" ss:Vertical="Center" ss:WrapText="1"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="CellAlt">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#1C1917"/>
      <Interior ss:Color="#FAFAF9" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Left" ss:Vertical="Center" ss:WrapText="1"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="CellCenter">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#1C1917"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="CellCenterAlt">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#1C1917"/>
      <Interior ss:Color="#FAFAF9" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="NumVnd">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#1C1917"/>
      <NumberFormat ss:Format="#,##0"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="NumVndAlt">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#1C1917"/>
      <Interior ss:Color="#FAFAF9" ss:Pattern="Solid"/>
      <NumberFormat ss:Format="#,##0"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="NumPct">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#44403C"/>
      <NumberFormat ss:Format="0.0%"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="NumPctAlt">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Color="#44403C"/>
      <Interior ss:Color="#FAFAF9" ss:Pattern="Solid"/>
      <NumberFormat ss:Format="0.0%"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="StatusGood">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#047857"/>
      <Interior ss:Color="#ECFDF5" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="StatusDanger">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#BE123C"/>
      <Interior ss:Color="#FFF1F2" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="StatusNeutral">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#44403C"/>
      <Interior ss:Color="#F5F5F4" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
    <Style ss:ID="TotalLabel">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#1C1917"/>
      <Interior ss:Color="#FDECE8" ss:Pattern="Solid"/>
      <Alignment ss:Horizontal="Left" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
      </Borders>
    </Style>
    <Style ss:ID="TotalVnd">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#8C1D24"/>
      <Interior ss:Color="#FDECE8" ss:Pattern="Solid"/>
      <NumberFormat ss:Format="#,##0 &quot;₫&quot;"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
      </Borders>
    </Style>
    <Style ss:ID="TotalPct">
      <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1" ss:Color="#8C1D24"/>
      <Interior ss:Color="#FDECE8" ss:Pattern="Solid"/>
      <NumberFormat ss:Format="0.0%"/>
      <Alignment ss:Horizontal="Right" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#8C1D24"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#DCC1B8"/>
      </Borders>
    </Style>
    <Style ss:ID="EmptyNote">
      <Font ss:FontName="Calibri" ss:Size="10" ss:Italic="1" ss:Color="#78716C"/>
      <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
      <Borders>
        <Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
        <Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#E7E5E4"/>
      </Borders>
    </Style>
  </Styles>
  <Worksheet ss:Name="Bao Cao Lai Lo PnL">
    <Table>
      <Column ss:Width="230"/>
      <Column ss:Width="135"/>
      <Column ss:Width="95"/>
      <Column ss:Width="105"/>
      <Column ss:Width="145"/>
      <Column ss:Width="280"/>

      <Row ss:Height="32">
        <Cell ss:MergeAcross="5" ss:StyleID="BannerTitle"><Data ss:Type="String">${escapeXml(branchName)} — BÁO CÁO LÃI LỖ &amp; GIÁ VỐN (P&amp;L)</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:MergeAcross="5" ss:StyleID="BannerSub"><Data ss:Type="String">Kỳ báo cáo: ${escapeXml(periodTitle)}   |   Ngày xuất: ${escapeXml(exportedAt)}   |   Đơn vị tiền tệ: VND</Data></Cell>
      </Row>
      <Row ss:Height="10"/>

      <Row ss:Height="24">
        <Cell ss:MergeAcross="5" ss:StyleID="SectionTitle"><Data ss:Type="String">1. TÓM TẮT CHỈ SỐ KINH DOANH (KPI)</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Doanh thu gộp</Data></Cell>
        <Cell ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.grossRevenueVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Số hóa đơn đã thanh toán</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiNum"><Data ss:Type="Number">${report.completedBillsCount || 0}</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Tổng giảm giá / chiết khấu</Data></Cell>
        <Cell ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.discountTotalVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Tỷ lệ giá vốn (Food Cost %)</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiPct"><Data ss:Type="Number">${(report.foodCostPercent || 0) / 100}</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Doanh thu thuần</Data></Cell>
        <Cell ss:StyleID="KpiVndHighlight"><Data ss:Type="Number">${Math.round(report.netRevenueVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Tỷ lệ hủy món &amp; hao hụt bếp</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiPct"><Data ss:Type="Number">${(report.voidLossRatioPercent || 0) / 100}</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Giá vốn hàng bán (COGS)</Data></Cell>
        <Cell ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.totalFoodCostVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Chi phí nhân công &amp; Quỹ thưởng</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.laborCostVnd || 0)}</Data></Cell>
      </Row>
      <Row ss:Height="22">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Lợi nhuận gộp (Gross Profit)</Data></Cell>
        <Cell ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.grossProfitVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Chi phí vận hành cố định</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiVnd"><Data ss:Type="Number">${Math.round(report.operatingExpensesVnd || 0)}</Data></Cell>
      </Row>
      <Row ss:Height="24">
        <Cell ss:StyleID="KpiLabel"><Data ss:Type="String">Lợi nhuận ròng (EBITDA)</Data></Cell>
        <Cell ss:StyleID="KpiVndHighlight"><Data ss:Type="Number">${Math.round(report.ebitdaVnd || 0)}</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiLabel"><Data ss:Type="String">Biên lợi nhuận ròng (%)</Data></Cell>
        <Cell ss:MergeAcross="1" ss:StyleID="KpiPct"><Data ss:Type="Number">${(report.ebitdaPercent || 0) / 100}</Data></Cell>
      </Row>
      <Row ss:Height="12"/>

      <Row ss:Height="24">
        <Cell ss:MergeAcross="5" ss:StyleID="SectionTitle"><Data ss:Type="String">2. CẤU TRÚC LÃI LỖ (P&amp;L WATERFALL)</Data></Cell>
      </Row>
      <Row ss:Height="24">
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Hạng Mục Tài Chính</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Số Tiền (VND)</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Tỷ Trọng (%)</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Định Mức (%)</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Đánh Giá</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Diễn Giải</Data></Cell>
      </Row>${waterfallRows}
      <Row ss:Height="24">
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">Lợi nhuận gộp (Doanh thu thuần - Giá vốn)</Data></Cell>
        <Cell ss:StyleID="TotalVnd"><Data ss:Type="Number">${Math.round(report.grossProfitVnd || 0)}</Data></Cell>
        <Cell ss:StyleID="TotalPct"><Data ss:Type="Number">${grossMarginPct / 100}</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">—</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">Tổng hợp</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">Trước chi phí nhân công &amp; cố định</Data></Cell>
      </Row>
      <Row ss:Height="26">
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">LỢI NHUẬN RÒNG (EBITDA)</Data></Cell>
        <Cell ss:StyleID="TotalVnd"><Data ss:Type="Number">${Math.round(report.ebitdaVnd || 0)}</Data></Cell>
        <Cell ss:StyleID="TotalPct"><Data ss:Type="Number">${(report.ebitdaPercent || 0) / 100}</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">—</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">${(report.ebitdaVnd || 0) >= 0 ? 'Có lãi' : 'Lỗ'}</Data></Cell>
        <Cell ss:StyleID="TotalLabel"><Data ss:Type="String">Sau khi trừ toàn bộ giá vốn, nhân công &amp; chi phí cố định</Data></Cell>
      </Row>
      <Row ss:Height="12"/>

      <Row ss:Height="24">
        <Cell ss:MergeAcross="5" ss:StyleID="SectionTitle"><Data ss:Type="String">3. CHI TIẾT CHI PHÍ VẬN HÀNH CỐ ĐỊNH TRONG KỲ (${expenses.length} khoản)</Data></Cell>
      </Row>
      <Row ss:Height="24">
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">STT</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Kỳ Tháng</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Danh Mục</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Tên Khoản Chi</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Số Tiền (VND)</Data></Cell>
        <Cell ss:StyleID="TableHeader"><Data ss:Type="String">Ghi Chú</Data></Cell>
      </Row>${expenseRows}
    </Table>
  </Worksheet>
</Workbook>`;
}

/**
 * Kích hoạt tải xuống file Excel (.xls) cho báo cáo P&L.
 */
export function downloadPnlExcel(
  report: PnlReportDto,
  period: 'month' | 'quarter' | 'year',
): void {
  const xml = buildPnlExcelXml(report, period);
  const blob = new Blob(['\uFEFF' + xml], {
    type: 'application/vnd.ms-excel;charset=utf-8;',
  });
  const now = new Date();
  const dateTag = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}`;
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `bao-cao-lai-lo-pnl-${period}-${dateTag}.xls`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}
