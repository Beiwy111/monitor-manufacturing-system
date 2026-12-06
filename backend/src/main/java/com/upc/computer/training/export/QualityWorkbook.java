package com.upc.computer.training.export;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import java.io.*;
import java.util.*;
/** Only explicitly selected persisted fields become cells; strings are never formulas. */
public final class QualityWorkbook {
    public static byte[] render(Map<String,Object> summary,List<Map<String,Object>> items,List<Map<String,Object>> rounds)throws IOException{
        try(var workbook=new XSSFWorkbook();var output=new ByteArrayOutputStream()){
            var header=workbook.createCellStyle();header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());header.setFillPattern(FillPatternType.SOLID_FOREGROUND);var font=workbook.createFont();font.setBold(true);font.setColor(IndexedColors.WHITE.getIndex());header.setFont(font);
            var sheet=workbook.createSheet("质检摘要");row(sheet,0,List.of("字段","已保存内容"),header);
            String[][] fields={{"检验单","inspection_no"},{"生产工单","work_order_no"},{"生产计划","plan_no"},{"批次","batch_no"},{"记录版本（流水ID）","revision"},{"检验结果","inspection_result"},{"检验状态","inspection_status"},{"抽检数量","sample_quantity"},{"合格数量","qualified_quantity"},{"不合格数量","unqualified_quantity"},{"检验时间","inspected_at"},{"记录更新时间","updated_at"}};
            for(int i=0;i<fields.length;i++)row(sheet,i+1,Arrays.asList(fields[i][0],summary.get(fields[i][1])),null);sheet.setColumnWidth(0,26*256);sheet.setColumnWidth(1,52*256);sheet.createFreezePane(0,1);
            table(workbook,"检测项",new String[]{"项目编码","检测项目","标准","实测","单位","结果","缺陷级别","备注"},new String[]{"item_code","item_name","standard_value","measured_value","unit","result","defect_level","remark"},items,header);
            table(workbook,"检验版本历史",new String[]{"版本流水ID","事件","记录时间","操作者","检验类型","状态","结果","抽检数","合格数","不合格数"},new String[]{"round_id","event_type","recorded_at","operator_name","inspection_type","inspection_status","inspection_result","sample_quantity","qualified_quantity","unqualified_quantity"},rounds,header);
            workbook.write(output);return output.toByteArray();
        }
    }
    private static void table(Workbook workbook,String name,String[] titles,String[] fields,List<Map<String,Object>> values,CellStyle style){
        var sheet=workbook.createSheet(name);row(sheet,0,Arrays.asList(titles),style);for(int i=0;i<values.size();i++){var record=values.get(i);row(sheet,i+1,Arrays.stream(fields).map(record::get).toList(),null);}sheet.createFreezePane(0,1);for(int i=0;i<fields.length;i++)sheet.setColumnWidth(i,22*256);sheet.setAutoFilter(new CellRangeAddress(0,Math.max(0,values.size()),0,fields.length-1));
    }
    private static void row(Sheet sheet,int index,List<?> values,CellStyle style){
        var row=sheet.createRow(index);for(int i=0;i<values.size();i++){var cell=row.createCell(i);Object value=values.get(i);if(value instanceof Number number&&Math.abs(number.doubleValue())<1e12)cell.setCellValue(number.doubleValue());else cell.setCellValue(value==null?"":String.valueOf(value));if(style!=null)cell.setCellStyle(style);}
    }
}
