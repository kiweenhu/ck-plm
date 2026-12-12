package cn.ck.plm.part.mapper.impl.postgresql;

import cn.ck.plm.part.entity.Part;
import cn.ck.plm.part.mapper.PartMapper;
import org.apache.ibatis.annotations.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

@Mapper
@ConditionalOnProperty(name = "plm.database.type", havingValue = "postgresql", matchIfMissing = true)
public interface PostgreSqlPartMapper extends PartMapper {

    @Override
    @Insert("INSERT INTO ck_part (oid, name, number, description, type_definition_code, " +
            "container_oid, container_type, folder_oid, stage_oid, cls_oid, " +
            "creator, created_at, updater, updated_at) " +
            "VALUES (#{oid}, #{name}, #{number}, #{description}, #{typeDefinitionCode}, " +
            "#{containerOid}, #{containerType}, #{folderOid}, #{stageOid}, #{clsOid}, " +
            "#{creator}, #{createdAt}, #{updater}, #{updatedAt})")
    int insert(Part part);

    @Override
    @Update("UPDATE ck_part SET name = #{name}, number = #{number}, description = #{description}, " +
            "type_definition_code = #{typeDefinitionCode}, " +
            "container_oid = #{containerOid}, container_type = #{containerType}, folder_oid = #{folderOid}, stage_oid = #{stageOid}, " +
            "cls_oid = #{clsOid}, " +
            "updater = #{updater}, updated_at = #{updatedAt} " +
            "WHERE oid = #{oid}")
    int update(Part part);

    @Override
    @Delete("DELETE FROM ck_part WHERE oid = #{oid}")
    int deleteByOid(@Param("oid") String oid);

    String SELECT_COLUMNS = "SELECT oid, name, number, description, type_definition_code, " +
            "container_oid, container_type, folder_oid, stage_oid, cls_oid, " +
            "creator, created_at, updater, updated_at FROM ck_part ";

    @Select(SELECT_COLUMNS + "WHERE oid = #{oid}")
    @Results(id = "partResult", value = {
            @Result(property = "oid",               column = "oid"),
            @Result(property = "name",              column = "name"),
            @Result(property = "number",            column = "number"),
            @Result(property = "description",       column = "description"),
            @Result(property = "typeDefinitionCode", column = "type_definition_code"),
            @Result(property = "containerOid",      column = "container_oid"),
            @Result(property = "containerType",     column = "container_type"),
            @Result(property = "folderOid",         column = "folder_oid"),
            @Result(property = "stageOid",          column = "stage_oid"),
            @Result(property = "clsOid",            column = "cls_oid"),
            @Result(property = "creator",           column = "creator"),
            @Result(property = "createdAt",         column = "created_at"),
            @Result(property = "updater",           column = "updater"),
            @Result(property = "updatedAt",         column = "updated_at")
    })
    @Override
    Part selectByOid(@Param("oid") String oid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE container_oid = #{containerOid} ORDER BY created_at DESC")
    @ResultMap("partResult")
    List<Part> selectByContainerOid(@Param("containerOid") String containerOid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE type_definition_code = #{typeDefinitionCode} AND name = #{name} " +
            "ORDER BY created_at ASC LIMIT 1")
    @ResultMap("partResult")
    Part selectByTypeAndName(@Param("typeDefinitionCode") String typeDefinitionCode,
                             @Param("name") String name);

    @Override
    @Select("<script>" +
            "SELECT oid, name, number, description, type_definition_code, " +
            "container_oid, container_type, folder_oid, stage_oid, cls_oid, " +
            "creator, created_at, updater, updated_at FROM ck_part " +
            "WHERE container_oid = #{containerOid} " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "AND (name ILIKE '%' || #{keyword} || '%' OR number ILIKE '%' || #{keyword} || '%') " +
            "</if>" +
            "ORDER BY created_at DESC" +
            "</script>")
    @ResultMap("partResult")
    List<Part> selectByContainerAndKeyword(@Param("containerOid") String containerOid, @Param("keyword") String keyword);

    @Override
    @Select(SELECT_COLUMNS + "WHERE container_oid = #{containerOid} AND stage_oid = #{stageOid} ORDER BY created_at DESC")
    @ResultMap("partResult")
    List<Part> selectByContainerAndStage(@Param("containerOid") String containerOid,
                                      @Param("stageOid") String stageOid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE folder_oid = #{folderOid} ORDER BY created_at DESC")
    @ResultMap("partResult")
    List<Part> selectByFolderOid(@Param("folderOid") String folderOid);

    @Override
    @Select(SELECT_COLUMNS + "WHERE cls_oid = #{clsOid} ORDER BY created_at DESC")
    @ResultMap("partResult")
    List<Part> selectByClassificationOid(@Param("clsOid") String clsOid);

    @Override
    @Select("SELECT COUNT(*) FROM ck_part WHERE cls_oid = #{classificationOid}")
    int countByClassificationOid(@Param("classificationOid") String classificationOid);

    @Override
    @Select(SELECT_COLUMNS + "ORDER BY created_at DESC")
    @ResultMap("partResult")
    List<Part> selectAll();
}
