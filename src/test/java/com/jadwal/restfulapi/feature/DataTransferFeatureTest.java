package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSpecialization;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.LabSpecialization;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.LecturerSchedule;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Religion;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.CourseScheduleRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LabGroupRepository;
import com.jadwal.restfulapi.repository.LectureLecturerRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;
import com.jadwal.restfulapi.repository.SessionRepository;
import com.jadwal.restfulapi.repository.SpecializationRepository;
import com.jadwal.restfulapi.repository.SubMajorRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.support.TestData;
import com.jadwal.restfulapi.util.FixedCategory;

import jakarta.persistence.EntityManager;

/** Import / export XLSX & CSV lewat {@code /api/v1/data/{type}/...}. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DataTransferFeatureTest {

    private static final String BASE = "/api/v1/data";
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager entityManager;
    @Autowired private UserRepository userRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private ScheduleRepository scheduleRepository;
    @Autowired private TimelineGenerationRepository timelineGenerationRepository;
    @Autowired private CourseScheduleRepository courseScheduleRepository;
    @Autowired private LectureRepository lectureRepository;
    @Autowired private LectureLecturerRepository lectureLecturerRepository;
    @Autowired private FreeTableRepository freeTableRepository;
    @Autowired private SpecializationRepository specializationRepository;
    @Autowired private SubMajorRepository subMajorRepository;
    @Autowired private LabGroupRepository labGroupRepository;

    /** Batas baris codec, disalin supaya test tidak bergantung pada visibilitas field. */
    private static final class TabularFileCodecLimits {
        static final int MAX = com.jadwal.restfulapi.transfer.TabularFileCodec.MAX_DATA_ROWS;
    }

    @Autowired private TestData fx;
    private User admin;
    private String superToken;
    private String pmToken;
    private String baaToken;
    private String prodiToken;
    private String ntHumToken;
    private Category informatika;
    private Category sipil;
    private Category umum;
    private Specialization networking;
    private Specialization database;
    private List<Schedule> slots;

    @BeforeEach
    void setUp() {

        admin = fx.user(Role.SUPERADMIN, "dt-super", null);
        superToken = fx.token(admin);
        pmToken = fx.token(fx.user(Role.PM, "dt-pm", null));
        baaToken = fx.token(fx.user(Role.BAA, "dt-baa", null));
        informatika = fx.category("Informatika DT", admin);
        sipil = fx.category("Sipil DT", admin);
        prodiToken = fx.token(fx.user(Role.PRODI, "dt-prodi", informatika));
        ntHumToken = fx.token(fx.user(Role.NTHUM, "dt-nthum", null));
        umum = categoryRepository.findAllByNameIgnoreCase(FixedCategory.UMUM).stream()
                .filter(c -> c.getDeletedAt() == null).findFirst().orElseThrow();

        networking = specialization("Networking DT");
        database = specialization("Database DT");
        slots = fx.sortedSchedules();

        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(false);
        freeTableRepository.save(freeTable);
        flushAndClear();
    }

    // ------------------------------------------------------------------ rooms

    @Test
    @DisplayName("room export (xlsx) contains a header row and every room with its lab type")
    void roomExportXlsx() throws Exception {
        LabGroup lab = labGroup("Lab Jaringan DT");
        Room room = fx.room("DT-101", admin);
        room.setLabGroupId(lab);
        roomRepository.save(room);
        flushAndClear();

        byte[] bytes = mockMvc.perform(get(BASE + "/room/export?format=xlsx").header("Token", pmToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString(".xlsx")))
                .andReturn().getResponse().getContentAsByteArray();

        List<List<String>> table = readXlsx(bytes);
        assertThat(table.get(0)).containsExactly("ID", "Name", "Capacity", "Lab Type");
        assertThat(table).anySatisfy(r -> assertThat(r).containsExactly(room.getId(), "DT-101", "40", "Lab Jaringan DT"));
    }

    @Test
    @DisplayName("room export (csv) is UTF-8 with BOM and neutralises spreadsheet formulas")
    void roomExportCsv() throws Exception {
        fx.room("=HYPERLINK(\"x\")", admin);
        flushAndClear();

        byte[] bytes = mockMvc.perform(get(BASE + "/room/export?format=csv").header("Token", superToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv).contains("ID,Name,Capacity,Lab Type");
        assertThat(csv).contains("'=HYPERLINK");
    }

    @Test
    @DisplayName("room import creates new rooms, updates existing ones by name and resolves lab types")
    void roomImportCreatesAndUpdates() throws Exception {
        labGroup("Lab Multimedia DT");
        Room existing = fx.room("DT-EXIST", admin);
        flushAndClear();

        importFile("room", superToken, csv("Name,Capacity,Lab Type",
                "DT-NEW,35,Lab Multimedia DT",
                "dt-exist,60,"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.updated").value(1));

        flushAndClear();
        Room created = roomRepository.findByNameAndDeletedAtIsNull("DT-NEW").orElseThrow();
        assertThat(created.getCapacity()).isEqualTo(35);
        assertThat(created.getLabGroupId().getName()).isEqualTo("Lab Multimedia DT");
        // Dicocokkan tanpa peduli huruf besar; nama di file yang disimpan (bisa dipakai membetulkan kapitalisasi).
        Room updated = roomRepository.findById(existing.getId()).orElseThrow();
        assertThat(updated.getCapacity()).isEqualTo(60);
        assertThat(updated.getName()).isEqualTo("dt-exist");
        assertThat(updated.getLabGroupId()).isNull();
    }

    @Test
    @DisplayName("an exported file can be imported back unchanged (round trip), including renames via ID")
    void roomRoundTripAndRenameById() throws Exception {
        Room room = fx.room("DT-OLD", admin);
        flushAndClear();

        importFile("room", pmToken, xlsx(new String[] { "ID", "Name", "Capacity" },
                new String[] { room.getId(), "DT-RENAMED", "40" }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1));
        flushAndClear();
        assertThat(roomRepository.findById(room.getId()).orElseThrow().getName()).isEqualTo("DT-RENAMED");

        byte[] exported = mockMvc.perform(get(BASE + "/room/export?format=xlsx").header("Token", pmToken))
                .andReturn().getResponse().getContentAsByteArray();
        importFile("room", pmToken, new MockMultipartFile("file", "rooms.xlsx", "application/octet-stream", exported))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(0));
    }

    @Test
    @DisplayName("one invalid row rejects the whole file and reports every problem with its Excel row number")
    void importIsAllOrNothing() throws Exception {
        importFile("room", superToken, csv("Name,Capacity,Lab Type",
                "DT-OK,30,",
                "DT-BAD,2,",
                ",30,",
                "DT-LAB,30,No Such Lab"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors[0].row").value(4)) // baris 2 = contoh, data mulai baris 3
                .andExpect(jsonPath("$.errors[1].row").value(5))
                .andExpect(jsonPath("$.errors[2].message", containsString("No Such Lab")));

        flushAndClear();
        assertThat(roomRepository.findByNameAndDeletedAtIsNull("DT-OK")).isEmpty();
    }

    @Test
    @DisplayName("semicolon-separated CSV (Excel with Indonesian locale) is detected automatically")
    void semicolonCsv() throws Exception {
        importFile("room", superToken, csv("Name;Capacity", "DT-SEMI;25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1));
    }

    @Test
    @DisplayName("duplicate rows in one file and a missing Name column are rejected")
    void duplicatesAndMissingColumns() throws Exception {
        importFile("room", superToken, csv("Name,Capacity", "DT-DUP,30", "dt-dup,40"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Row 3")));
        importFile("room", superToken, csv("Room,Capacity", "DT-X,30"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Missing Column \"Name\"")));
    }

    @Test
    @DisplayName("thousands of empty (formatted) rows before the data are ignored, not silently truncated")
    void blankRowsDoNotTruncate() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Data");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Name");
            header.createCell(1).setCellValue("Capacity");
            org.apache.poi.ss.usermodel.CellStyle style = workbook.createCellStyle();
            sheet.createRow(1).createCell(0).setCellValue(EXAMPLE_LINE);
            for (int r = 2; r <= TabularFileCodecLimits.MAX + 500; r++)
                sheet.createRow(r).createCell(0).setCellStyle(style); // baris kosong berformat
            Row data = sheet.createRow(TabularFileCodecLimits.MAX + 600);
            data.createCell(0).setCellValue("DT-FAR");
            data.createCell(1).setCellValue(30);
            workbook.write(out);
            importFile("room", superToken, new MockMultipartFile("file", "far.xlsx", "application/octet-stream",
                    out.toByteArray()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.created").value(1));
        }
        assertThat(roomRepository.findByNameAndDeletedAtIsNull("DT-FAR")).isPresent();
    }

    @Test
    @DisplayName("formula cells use the value Excel last calculated")
    void formulaCellsUseCachedValue() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Data");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Name");
            header.createCell(1).setCellValue("Capacity");
            sheet.createRow(1).createCell(0).setCellValue(EXAMPLE_LINE);
            Row row = sheet.createRow(2);
            row.createCell(0).setCellFormula("\"DT-\"&\"FORMULA\"");
            row.createCell(1).setCellFormula("20+5");
            workbook.getCreationHelper().createFormulaEvaluator().evaluateAll(); // seperti Excel saat menyimpan
            workbook.write(out);
            importFile("room", superToken, new MockMultipartFile("file", "f.xlsx", "application/octet-stream",
                    out.toByteArray()))
                    .andExpect(status().isOk());
        }
        assertThat(roomRepository.findByNameAndDeletedAtIsNull("DT-FORMULA").orElseThrow().getCapacity()).isEqualTo(25);
    }

    @Test
    @DisplayName("files that are not real xlsx / csv get a readable 400")
    void unreadableFiles() throws Exception {
        importFile("room", superToken, new MockMultipartFile("file", "fake.xlsx", "application/octet-stream",
                "Name,Capacity\nX,30".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Valid .xlsx")));
        importFile("room", superToken, new MockMultipartFile("file", "rooms.pdf", "application/pdf", new byte[] { 1 }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString(".xlsx Or .csv")));
        importFile("room", superToken, csv("Name,Capacity", "\"DT-UNCLOSED,30"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Prodi Admin cannot take over another prodi's (non-interdisciplinary) course name")
    void prodiAdminCourseNameCollision() throws Exception {
        fx.course("Mekanika DT", 2, false, sipil, admin);
        flushAndClear();

        importFile("course", prodiToken, csv("Name,SKS,Capacity,Odd Semester", "Mekanika DT,2,30,Yes"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Already Used In Sipil DT")));
        flushAndClear();
        assertThat(courseRepository.findByNameAndDeletedAtIsNull("Mekanika DT").orElseThrow().getCategoryId().getId())
                .isEqualTo(sipil.getId());
    }

    @Test
    @DisplayName("names are saved exactly as written (only trimmed), so a round trip never alters them")
    void namesAreNotNormalised() throws Exception {
        importFile("specialization", superToken, csv("Name", "  Data  Mining DT  "))
                .andExpect(status().isOk());
        assertThat(specializationRepository.findByNameAndDeletedAtIsNull("Data  Mining DT")).isPresent();
    }

    // ------------------------------------------------------- access & routing

    @Test
    @DisplayName("import follows the same roles as the create/edit endpoints; export follows the list endpoints")
    void roleChecks() throws Exception {
        importFile("room", prodiToken, csv("Name,Capacity", "DT-P,30")).andExpect(status().isForbidden());
        importFile("lab", pmToken, csv("Name", "Lab P")).andExpect(status().isForbidden());
        importFile("lecturer", baaToken, csv("Name", "X")).andExpect(status().isForbidden());
        importFile("submajor", superToken, csv("Name", "X")).andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/course/export").header("Token", pmToken)).andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/room/export")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/room/export").header("Token", "not-a-session")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("users and categories have no import/export; unknown types are 404")
    void usersAndCategoriesAreNotAvailable() throws Exception {
        for (String type : List.of("user", "users", "category", "prodi")) {
            mockMvc.perform(get(BASE + "/" + type + "/export").header("Token", superToken))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("templates have the header plus an example row in row 2; xlsx also has a Guide sheet with notes")
    void templates() throws Exception {
        byte[] bytes = mockMvc.perform(get(BASE + "/course/template?format=xlsx").header("Token", superToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(2);
            Row example = sheet.getRow(1);
            assertThat(example.getCell(0).getStringCellValue()).isEqualTo("EXAMPLE (not imported)");
            assertThat(example.getCell(11).getStringCellValue()).isEqualTo("Web Development; Software Engineering");
            assertThat(workbook.getFontAt(example.getCell(1).getCellStyle().getFontIndex()).getItalic()).isTrue();
            Sheet guide = workbook.getSheet("Guide");
            assertThat(guide).isNotNull();
            List<String> guideText = new ArrayList<>();
            guide.forEach(r -> r.forEach(c -> guideText.add(c.getStringCellValue())));
            assertThat(String.join("\n", guideText)).contains("NEVER imported").contains("\"A;B\", \"A; B\" and \"A ; B\"");
        }
        String csvTemplate = mockMvc.perform(get(BASE + "/room/template?format=csv").header("Token", superToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csvTemplate.strip().lines().toList())
                .containsExactly("\uFEFFID,Name,Capacity,Lab Type", "EXAMPLE (not imported),Lab 302,40,Computer Lab");
        mockMvc.perform(get(BASE + "/room/template?format=pdf").header("Token", superToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("a template downloaded and filled in from row 3 imports everything except the example row")
    void filledTemplateSkipsExampleRow() throws Exception {
        byte[] template = mockMvc.perform(get(BASE + "/specialization/template?format=csv").header("Token", superToken))
                .andReturn().getResponse().getContentAsByteArray();
        String filled = new String(template, StandardCharsets.UTF_8) + ",Data Mining DT\r\n";
        importFile("specialization", superToken,
                new MockMultipartFile("file", "spec.csv", "text/csv", filled.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.exampleRow").value(2));
        flushAndClear();
        assertThat(specializationRepository.findAll()).extracting(Specialization::getName)
                .contains("Data Mining DT").doesNotContain("Web Development");

        // Baris 2 tetap dilewati walau berisi data asli (bukan penanda EXAMPLE).
        importFile("specialization", superToken, rawCsv("Name", "Real But Row 2", "Row Three DT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1));
        flushAndClear();
        assertThat(specializationRepository.findAll()).extracting(Specialization::getName)
                .contains("Row Three DT").doesNotContain("Real But Row 2");

        importFile("specialization", superToken, rawCsv("Name", "Only The Example"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Row 2 Is The Example Row")));
    }

    @Test
    @DisplayName("exports of importable tabs start with the example row, the timeline export does not")
    void exportsHaveExampleRow() throws Exception {
        fx.room("DT-EX", admin);
        flushAndClear();
        List<List<String>> table = readXlsx(mockMvc.perform(get(BASE + "/room/export?format=xlsx")
                .header("Token", superToken)).andReturn().getResponse().getContentAsByteArray());
        assertThat(table.get(1).get(0)).isEqualTo("EXAMPLE (not imported)");
        assertThat(table).anySatisfy(r -> assertThat(r.get(1)).isEqualTo("DT-EX"));

        String timeline = mockMvc.perform(get(BASE + "/timeline/export?format=csv").header("Token", superToken))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(timeline).doesNotContain("EXAMPLE");
    }

    @Test
    @DisplayName("list cells work with or without spaces around ;, with line breaks and non-breaking spaces")
    void listSeparatorsAreTrimmed() throws Exception {
        importFile("lab", superToken, csv("Name,Specializations",
                "Lab A DT,Networking DT;Database DT",
                "Lab B DT,Networking DT ; Database DT",
                "Lab C DT,\"  Networking DT\u00A0;\u00A0 Database DT ;\"",
                "Lab D DT,\"Networking DT\nDatabase DT\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(4));
        flushAndClear();
        for (String name : List.of("Lab A DT", "Lab B DT", "Lab C DT", "Lab D DT"))
            assertThat(labSpecializationNames(name)).as(name).containsExactlyInAnyOrder("Networking DT", "Database DT");

        importFile("lab", superToken, csv("Name,Specializations", "Lab E DT,\"Networking DT, Database DT\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Separate Items With ; Not ,")));
    }

    @Test
    @DisplayName("import is blocked while a timeline is being generated")
    void importBlockedDuringGeneration() throws Exception {
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(true);
        freeTableRepository.save(freeTable);
        flushAndClear();

        importFile("room", superToken, csv("Name,Capacity", "DT-GEN,30")).andExpect(status().isConflict());
    }

    // ------------------------------------------------- labs / specializations

    @Test
    @DisplayName("lab import sets specializations by name and replaces them on update")
    void labImport() throws Exception {
        importFile("lab", baaToken, csv("Name,Specializations", "Lab Net DT,Networking DT; database dt"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(1));
        flushAndClear();
        assertThat(labSpecializationNames("Lab Net DT")).containsExactlyInAnyOrder("Networking DT", "Database DT");

        importFile("lab", baaToken, csv("Name,Specializations", "Lab Net DT,Database DT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
        flushAndClear();
        assertThat(labSpecializationNames("Lab Net DT")).containsExactly("Database DT");

        importFile("lab", baaToken, csv("Name,Specializations", "Lab Net DT,Unknown Spec"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Unknown Spec")));
    }

    @Test
    @DisplayName("specialization and sub major import (sub majors always go to the Prodi Admin's own prodi)")
    void specializationAndSubMajorImport() throws Exception {
        importFile("specialization", ntHumToken, csv("Name", "AI DT", "networking dt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.updated").value(1));

        importFile("submajor", prodiToken, csv("Name", "Software DT", "Data Science DT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(2));
        flushAndClear();
        assertThat(subMajorRepository.findAllByCategoryIdAndDeletedAtIsNull(informatika))
                .extracting(SubMajor::getName).containsExactlyInAnyOrder("Software DT", "Data Science DT");

        byte[] exported = mockMvc.perform(get(BASE + "/submajor/export?format=csv").header("Token", prodiToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(exported, StandardCharsets.UTF_8)).contains("Software DT").contains("Data Science DT");
    }

    // ---------------------------------------------------------------- courses

    @Test
    @DisplayName("course import (super admin): category, sub major, specializations, flags and defaults")
    void courseImportBySuperAdmin() throws Exception {
        subMajor("FSD DT", informatika);
        flushAndClear();

        importFile("course", superToken, csv(
                "Name,Category,Sub Major,SKS,Lecturer Count,Capacity,Odd Semester,Lab,Interdiscipline,Active,Specializations",
                "Jaringan Komputer DT,informatika dt,FSD DT,3,2,40,Yes,No,Yes,No,Networking DT; Database DT",
                "Struktur Beton DT,Sipil DT,,2,,30,No,,,,"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(2));
        flushAndClear();

        Course jarkom = courseRepository.findByNameAndDeletedAtIsNull("Jaringan Komputer DT").orElseThrow();
        assertThat(jarkom.getCategoryId().getId()).isEqualTo(informatika.getId());
        assertThat(jarkom.getSubMajorId().getName()).isEqualTo("FSD DT");
        assertThat(jarkom.getSksCount()).isEqualTo(3);
        assertThat(jarkom.getLecturerCount()).isEqualTo(2);
        assertThat(jarkom.getIsInterdiscipline()).isTrue();
        assertThat(jarkom.getIsActive()).isFalse();
        assertThat(jarkom.getCourseSpecializations()).extracting(cs -> cs.getSpecializationId().getName())
                .containsExactlyInAnyOrder("Networking DT", "Database DT");

        Course beton = courseRepository.findByNameAndDeletedAtIsNull("Struktur Beton DT").orElseThrow();
        assertThat(beton.getIsOdd()).isFalse();
        assertThat(beton.getLecturerCount()).isEqualTo(1);
        assertThat(beton.getIsActive()).isTrue();
        assertThat(beton.getIsLab()).isFalse();

        // Update: hanya kolom yang ada di file yang berubah; spesialisasi diganti.
        importFile("course", superToken, csv("Name,Capacity,Specializations", "jaringan komputer dt,55,Database DT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
        flushAndClear();
        Course updated = courseRepository.findById(jarkom.getId()).orElseThrow();
        assertThat(updated.getCapacity()).isEqualTo(55);
        assertThat(updated.getSksCount()).isEqualTo(3);
        assertThat(updated.getSubMajorId().getName()).isEqualTo("FSD DT");
        assertThat(updated.getCourseSpecializations()).extracting(CourseSpecialization::getSpecializationId)
                .extracting(Specialization::getName).containsExactly("Database DT");
    }

    @Test
    @DisplayName("course import validates required fields and ranges for new courses")
    void courseImportValidation() throws Exception {
        importFile("course", superToken, csv("Name,Category,SKS,Capacity,Odd Semester",
                "C1 DT,Informatika DT,9,40,Yes",
                "C2 DT,,2,40,Yes",
                "C3 DT,Informatika DT,2,40,",
                "C4 DT,Nope DT,2,40,Yes",
                "C5 DT,Informatika DT,2,40,maybe"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(5)))
                .andExpect(jsonPath("$.errors[0].message", containsString("SKS Must Be Between")))
                .andExpect(jsonPath("$.errors[1].message", containsString("Category Cannot Be Empty")))
                .andExpect(jsonPath("$.errors[2].message", containsString("Odd Semester")))
                .andExpect(jsonPath("$.errors[3].message", containsString("Nope DT")))
                .andExpect(jsonPath("$.errors[4].message", containsString("Yes Or No")));
    }

    @Test
    @DisplayName("Prodi Admin import: own prodi only; other prodis' interdisciplinary courses in the export are skipped")
    void courseImportByProdiAdmin() throws Exception {
        Course foreign = fx.course("Fisika Dasar DT", 2, false, sipil, admin);
        foreign.setIsInterdiscipline(true);
        courseRepository.save(foreign);
        fx.course("Algoritma DT", 3, false, informatika, admin);
        flushAndClear();

        byte[] exported = mockMvc.perform(get(BASE + "/course/export?format=xlsx").header("Token", prodiToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<List<String>> table = readXlsx(exported);
        assertThat(table).extracting(r -> r.get(1)).contains("Fisika Dasar DT", "Algoritma DT");

        importFile("course", prodiToken, new MockMultipartFile("file", "c.xlsx", "application/octet-stream", exported))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1))
                .andExpect(jsonPath("$.skipped", hasSize(1)))
                .andExpect(jsonPath("$.skipped[0].message", containsString("Fisika Dasar DT")));

        importFile("course", prodiToken, csv("Name,Category,SKS,Capacity,Odd Semester", "Baru DT,Sipil DT,2,30,Yes"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Informatika DT")));
        importFile("course", prodiToken, csv("Name,SKS,Capacity,Odd Semester", "Baru DT,2,30,Yes"))
                .andExpect(status().isOk());
        flushAndClear();
        assertThat(courseRepository.findByNameAndDeletedAtIsNull("Baru DT").orElseThrow().getCategoryId().getId())
                .isEqualTo(informatika.getId());
    }

    @Test
    @DisplayName("NTHUM Admin can only import courses into Umum / Entrepreneurship")
    void courseImportByNtHum() throws Exception {
        importFile("course", ntHumToken, csv("Name,Category,SKS,Capacity,Odd Semester",
                "Pancasila DT,Umum,2,100,Yes"))
                .andExpect(status().isOk());
        importFile("course", ntHumToken, csv("Name,Category,SKS,Capacity,Odd Semester",
                "Termodinamika DT,Sipil DT,2,100,Yes"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("Not Permitted")));
        flushAndClear();
        assertThat(courseRepository.findByNameAndDeletedAtIsNull("Pancasila DT").orElseThrow().getCategoryId().getId())
                .isEqualTo(umum.getId());
    }

    // -------------------------------------------------------------- lecturers

    @Test
    @DisplayName("lecturer import: gender/religion aliases, specializations and DLB availability ranges")
    void lecturerImport() throws Exception {
        String range = slots.get(0).getTimeStart().format(HHMM) + "-" + slots.get(1).getTimeEnd().format(HHMM);
        importFile("lecturer", superToken, csv(
                "Name,Category,Gender,Religion,Interdiscipline,Active,Specializations,Monday,Tuesday",
                "Budi DT,Informatika DT,L,Kristen,No,Yes,Networking DT," + range + ",",
                "Siti DT,Informatika DT,Female,Islam,,,,,"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(2));
        flushAndClear();

        Lecturer budi = lecturerByName("Budi DT");
        assertThat(budi.getIsMale()).isTrue();
        assertThat(budi.getReligion()).isEqualTo(Religion.CHRISTIAN);
        assertThat(budi.getLecturerSpecializations()).extracting(ls -> ls.getSpecializationId().getName())
                .containsExactly("Networking DT");
        assertThat(budi.getLecturerSchedules()).hasSize(1);
        LecturerSchedule monday = budi.getLecturerSchedules().iterator().next();
        assertThat(monday.getDay()).isEqualTo(Day.MONDAY);
        assertThat(monday.getLecturerScheduleTimes()).extracting(t -> t.getScheduleId().getId())
                .containsExactlyInAnyOrder(slots.get(0).getId(), slots.get(1).getId());
        assertThat(lecturerByName("Siti DT").getLecturerSchedules()).isEmpty();

        // Export -> availability ditulis sebagai rentang yang sama; import ulang tidak mengubah apa-apa.
        byte[] exported = mockMvc.perform(get(BASE + "/lecturer/export?format=xlsx").header("Token", superToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<List<String>> table = readXlsx(exported);
        int mondayColumn = table.get(0).indexOf("Monday");
        assertThat(table).filteredOn(r -> r.get(1).equals("Budi DT")).singleElement()
                .satisfies(r -> assertThat(r.get(mondayColumn)).isEqualTo(range));

        importFile("lecturer", superToken, new MockMultipartFile("file", "l.xlsx", "application/octet-stream", exported))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(0));
        flushAndClear();
        assertThat(lecturerByName("Budi DT").getLecturerSchedules()).hasSize(1);
    }

    @Test
    @DisplayName("lecturer availability must line up with time slots")
    void lecturerAvailabilityValidation() throws Exception {
        importFile("lecturer", superToken, csv("Name,Category,Gender,Religion,Monday,Friday",
                "X DT,Informatika DT,Male,Islam,07:31-09:00,",
                "Y DT,Informatika DT,Male,Islam,,not a time"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[0].message", containsString("No Time Slot Starts At 07:31")))
                .andExpect(jsonPath("$.errors[1].message", containsString("Friday")));
    }

    @Test
    @DisplayName("lecturers with the same name must be told apart with the ID column")
    void lecturerAmbiguousName() throws Exception {
        fx.lecturer("Kembar DT", informatika, admin);
        Lecturer second = fx.lecturer("Kembar DT", informatika, admin);
        flushAndClear();

        importFile("lecturer", superToken, csv("Name,Active", "Kembar DT,No"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message", containsString("ID Column")));
        importFile("lecturer", superToken, csv("ID,Name,Active", second.getId() + ",Kembar DT,No"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
        flushAndClear();
        assertThat(lecturerRepository.findById(second.getId()).orElseThrow().getIsActive()).isFalse();
    }

    // --------------------------------------------------------------- timeline

    @Test
    @DisplayName("timeline is export-only: rows per session, lab spans 3 slots, conflicts flagged")
    void timelineExportOnly() throws Exception {
        TimelineGeneration timeline = fx.timelineGeneration(admin);
        Room room = fx.room("DT-TL", admin);
        Lecturer dosen = fx.lecturer("Dosen TL DT", informatika, admin);
        Course web = fx.course("Web DT", 2, false, informatika, admin);
        Course lab = fx.course("Praktikum DT", 1, true, informatika, admin);
        fx.lecture(timeline, web, "A", false, 2, Day.MONDAY, slots.get(0), room, dosen);
        fx.lecture(timeline, lab, "A", true, 1, Day.MONDAY, slots.get(1), room, null);
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setTimelineGenerationId(timeline);
        freeTable.setPreviousTimelineGenerationId(null);
        freeTableRepository.save(freeTable);
        flushAndClear();

        byte[] bytes = mockMvc.perform(get(BASE + "/timeline/export?format=xlsx").header("Token", prodiToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<List<String>> table = readXlsx(bytes);
        assertThat(table.get(0)).startsWith("Day", "Start", "End", "Course");
        assertThat(table).hasSize(3);
        List<String> webRow = table.get(1);
        assertThat(webRow.subList(0, 4)).containsExactly("Monday", slots.get(0).getTimeStart().format(HHMM),
                slots.get(1).getTimeEnd().format(HHMM), "Web DT");
        assertThat(webRow.get(7)).isEqualTo("Dosen TL DT");
        assertThat(webRow.get(11)).isEqualTo("Yes"); // overlap dengan lab di ruangan yang sama
        List<String> labRow = table.get(2);
        assertThat(labRow.get(2)).isEqualTo(slots.get(3).getTimeEnd().format(HHMM));
        assertThat(labRow.get(10)).isEqualTo("Lab");

        importFile("timeline", superToken, csv("Day", "Monday"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Can Only Be Exported")));
        mockMvc.perform(get(BASE + "/timeline/template").header("Token", superToken))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions importFile(String type, String token, MockMultipartFile file) throws Exception {
        ResultActions result = mockMvc.perform(multipart(BASE + "/" + type + "/import").file(file)
                .header("Token", token));
        flushAndClear();
        return result;
    }

    /** CSV seperti dari template: header, baris contoh (baris 2, selalu dilewati), lalu {@code rows}. */
    private static MockMultipartFile csv(String header, String... rows) {
        List<String> lines = new ArrayList<>();
        lines.add(header);
        lines.add(EXAMPLE_LINE);
        lines.addAll(List.of(rows));
        return rawCsv(lines.toArray(String[]::new));
    }

    private static MockMultipartFile rawCsv(String... lines) {
        return new MockMultipartFile("file", "data.csv", "text/csv",
                (String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static final String EXAMPLE_LINE = "EXAMPLE (not imported)";

    private static MockMultipartFile xlsx(String[] header, String[]... rows) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Data");
            List<String[]> all = new ArrayList<>();
            all.add(header);
            all.add(new String[] { EXAMPLE_LINE }); // baris 2 = contoh, selalu dilewati
            all.addAll(List.of(rows));
            for (int r = 0; r < all.size(); r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < all.get(r).length; c++) {
                    String value = all.get(r)[c];
                    if (r > 0 && value.matches("\\d+"))
                        row.createCell(c).setCellValue(Double.parseDouble(value)); // angka asli seperti di Excel
                    else
                        row.createCell(c).setCellValue(value);
                }
            }
            workbook.write(out);
            return new MockMultipartFile("file", "data.xlsx", "application/octet-stream", out.toByteArray());
        }
    }

    private static List<List<String>> readXlsx(byte[] bytes) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            DataFormatter formatter = new DataFormatter();
            List<List<String>> table = new ArrayList<>();
            Sheet sheet = workbook.getSheetAt(0);
            int width = sheet.getRow(0).getLastCellNum();
            for (Row row : sheet) {
                List<String> values = new ArrayList<>();
                for (int c = 0; c < width; c++)
                    values.add(row.getCell(c) == null ? "" : formatter.formatCellValue(row.getCell(c)));
                table.add(values);
            }
            return table;
        }
    }

    private Specialization specialization(String name) {
        Specialization s = new Specialization();
        s.setName(name);
        s.setCreatedBy(admin);
        s.setEditedBy(admin);
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        return specializationRepository.save(s);
    }

    private SubMajor subMajor(String name, Category category) {
        SubMajor s = new SubMajor();
        s.setName(name);
        s.setCategoryId(category);
        s.setCreatedBy(admin);
        s.setEditedBy(admin);
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        return subMajorRepository.save(s);
    }

    private LabGroup labGroup(String name) {
        LabGroup lab = new LabGroup();
        lab.setName(name);
        lab.setCreatedBy(admin);
        lab.setEditedBy(admin);
        lab.setCreatedAt(LocalDateTime.now());
        lab.setUpdatedAt(LocalDateTime.now());
        return labGroupRepository.save(lab);
    }

    private Set<String> labSpecializationNames(String labName) {
        LabGroup lab = labGroupRepository.findByDeletedAtIsNull().stream()
                .filter(l -> l.getName().equals(labName)).findFirst().orElseThrow();
        return lab.getLabSpecializations().stream().map(LabSpecialization::getSpecializationId)
                .map(Specialization::getName).collect(Collectors.toSet());
    }

    private Lecturer lecturerByName(String name) {
        return lecturerRepository.findAllByDeletedAtIsNull().stream()
                .filter(l -> l.getName().equals(name)).findFirst().orElseThrow();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
