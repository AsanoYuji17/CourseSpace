package cn.edu.course.catalog;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CourseCatalogService {
    private final CourseCatalogMapper mapper;

    public CourseCatalogService(CourseCatalogMapper mapper) {
        this.mapper = mapper;
    }

    public List<CourseClassRow> listClasses() {
        return mapper.findAllClasses();
    }
}
