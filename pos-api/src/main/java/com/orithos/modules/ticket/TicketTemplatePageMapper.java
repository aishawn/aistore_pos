package com.orithos.modules.ticket;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface TicketTemplatePageMapper {

    @Select("<script>SELECT p.* FROM ticket_template_page p"
            + " JOIN ticket_template t ON t.id = p.ticket_template_id"
            + " WHERE t.outlet_id = #{outletId} AND p.outlet_id = #{outletId}"
            + "<if test='ticketTemplateId != null'> AND p.ticket_template_id = #{ticketTemplateId}</if>"
            + " ORDER BY p.id DESC</script>")
    List<TicketTemplatePage> findAll(@Param("outletId") Long outletId,
                                     @Param("ticketTemplateId") Long ticketTemplateId);

    @Select("SELECT p.* FROM ticket_template_page p"
            + " JOIN ticket_template t ON t.id = p.ticket_template_id"
            + " WHERE p.id = #{id} AND t.outlet_id = #{outletId} AND p.outlet_id = #{outletId}")
    TicketTemplatePage findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO ticket_template_page (ticket_template_id, name, horizontal_panels, vertical_panels, page_width, page_height, page_margin, horizontal_panel_spacing, vertical_panel_spacing, cutting_width) "
            + "VALUES (#{ticketTemplateId}, #{name}, #{horizontalPanels}, #{verticalPanels}, #{pageWidth}, #{pageHeight}, #{pageMargin}, #{horizontalPanelSpacing}, #{verticalPanelSpacing}, #{cuttingWidth})")
    int insert(TicketTemplatePage p);

    @Update("UPDATE ticket_template_page SET name=#{name}, horizontal_panels=#{horizontalPanels}, vertical_panels=#{verticalPanels}, "
            + "page_width=#{pageWidth}, page_height=#{pageHeight}, page_margin=#{pageMargin}, "
            + "horizontal_panel_spacing=#{horizontalPanelSpacing}, vertical_panel_spacing=#{verticalPanelSpacing}, "
            + "cutting_width=#{cuttingWidth} WHERE id=#{id}")
    int update(TicketTemplatePage p);

    @Delete("DELETE FROM ticket_template_page WHERE id = #{id}")
    int delete(Long id);
}
