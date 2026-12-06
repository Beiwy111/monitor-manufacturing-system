package com.upc.computer.training.export;
import org.junit.jupiter.api.Test;
import org.apache.poi.ss.usermodel.*;
import java.util.*;
import java.io.*;
import static org.assertj.core.api.Assertions.*;
class QualityWorkbookTest {
    @Test void actualXlsxContainsPersistedIdentityQuantitiesAndTreatsFormulaLikeMeasurementsAsText()throws Exception{
        byte[] file=QualityWorkbook.render(Map.of("inspection_no","QI-1","work_order_no","WO-1","plan_no","PP-1","batch_no","B-1","revision",4L,"sample_quantity",10,"qualified_quantity",10,"inspection_result","PASSED"),List.of(Map.of("item_code","CHECK-1","item_name","=HYPERLINK(\"bad\")","measured_value","0.15")),List.of());
        try(var workbook=WorkbookFactory.create(new ByteArrayInputStream(file))){
            assertThat(workbook.getNumberOfSheets()).isEqualTo(3);var summary=workbook.getSheetAt(0);assertThat(summary.getRow(1).getCell(1).getStringCellValue()).isEqualTo("QI-1");assertThat(summary.getRow(2).getCell(1).getStringCellValue()).isEqualTo("WO-1");assertThat(summary.getRow(5).getCell(1).getNumericCellValue()).isEqualTo(4);
            var cell=workbook.getSheetAt(1).getRow(1).getCell(1);assertThat(cell.getCellType()).isEqualTo(CellType.STRING);assertThat(cell.getStringCellValue()).startsWith("=HYPERLINK");
        }
    }
    @Test void aValidEmptyInspectionStillExportsHeadersWithoutInventedMeasurements()throws Exception{
        try(var workbook=WorkbookFactory.create(new ByteArrayInputStream(QualityWorkbook.render(Map.of("inspection_no","QI-EMPTY"),List.of(),List.of())))){assertThat(workbook.getSheetAt(1).getPhysicalNumberOfRows()).isEqualTo(1);assertThat(workbook.getSheetAt(2).getPhysicalNumberOfRows()).isEqualTo(1);}
    }
}
