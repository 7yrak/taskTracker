package com.tasktracker.service;

import com.tasktracker.model.*;
import com.tasktracker.repository.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:bulkload;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect", "spring.jpa.show-sql=false"})
class TaskBulkLoadApiTest extends com.tasktracker.security.AuthTestSupport {
 @Autowired TaskBulkLoadService loader;
 @Autowired TaskService taskService;
 @Autowired ProjectRepository projects;
 @Autowired TeamMemberRepository members;
 @Autowired TaskRepository tasks;

 @Test void previewsAndCreatesOnlyChosenValidRowsWithTheirParents() throws Exception {
  projects.save(Project.builder().name("Carga Masiva").build());
  TeamMember ana=new TeamMember(); ana.setName("Ana Pérez"); ana.setEmail("ana.carga@example.test"); members.save(ana);
  byte[] template=loader.template();
  var output=new ByteArrayOutputStream();
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(template))) {
   var sheet=book.getSheet("Tareas");
   assertFalse(sheet.getDataValidations().isEmpty());
   assertEquals("Proyecto (obligatorio)",sheet.getRow(0).getCell(0).getStringCellValue());
   assertEquals("Inicio (opcional)",sheet.getRow(0).getCell(6).getStringCellValue());
   String[][] rows={
    {"Carga Masiva","Hija","Principal","ana perez","Nadie","","01/03/2027","05/03/2027","Alta","",""},
    {"Carga Masiva","Principal","","","","","","","","Completada","Detalle"},
    {"No existe","Otra","","","","","31/02/2027","","","",""}};
   for(int r=0;r<rows.length;r++) {
    var row=sheet.createRow(r+1);
    for(int c=0;c<rows[r].length;c++) if(!rows[r][c].isEmpty()) row.createCell(c).setCellValue(rows[r][c]);
   }
   book.write(output);
  }
  var file=new MockMultipartFile("file","carga.xlsx","application/octet-stream",output.toByteArray());
  var preview=loader.preview(file);
  assertEquals(3,preview.size());
  assertTrue(preview.get(0).errors().isEmpty());
  assertEquals(List.of("Ana Pérez"),preview.get(0).assignees());
  assertEquals(1,preview.get(0).warnings().size());
  assertEquals(2,preview.get(2).errors().size());
  long before=tasks.count();

  var alone=loader.apply(file,List.of(2));
  assertEquals(0,alone.imported());
  assertEquals(before,tasks.count());

  var result=loader.apply(file,List.of(2,3,4));
  assertEquals(2,result.imported());
  assertEquals(1,result.skipped());
  assertEquals(before+2,tasks.count());
  assertTrue(loader.preview(file).get(1).duplicate());

  var parent=tasks.findAll().stream().filter(t->t.getTitle().equals("Principal")).findFirst().orElseThrow();
  var child=tasks.findAll().stream().filter(t->t.getTitle().equals("Hija")).findFirst().orElseThrow();
  assertThrows(IllegalArgumentException.class,()->taskService.bulkDelete(List.of(child.getId(),parent.getId())));
  assertEquals(before+2,tasks.count());
  assertEquals(1,taskService.bulkDelete(List.of(child.getId())));
  assertEquals(1,taskService.bulkDelete(List.of(parent.getId())));
  assertEquals(before,tasks.count());
 }
}
