import streamlit as st

# importacion de las interfaces administrativas
from views.inicio import mostrar_inicio
from views.usuarios import mostrar_usuarios
from views.videojuegos import mostrar_videojuegos
from views.versiones import mostrar_versiones
from views.mundos import mostrar_mundos
from views.partidas import mostrar_partidas
from views.consultas import mostrar_consultas
from views.estadisticas import mostrar_estadisticas
from views.datos_sinteticos import mostrar_datos_sinteticos


# configuracion principal de la aplicacion
st.set_page_config(
    page_title="YAH Admin",
    layout="wide",
    initial_sidebar_state="expanded"
)


# muestra el menu lateral de navegacion
def menu_lateral():
    with st.sidebar:

        st.title("YAH ADMIN")
        st.caption("Panel administrativo")

        st.divider()

        opcion = st.radio(
            "Menu principal",
            [
                "Inicio",
                "Usuarios",
                "Videojuegos",
                "Versiones",
                "Mundos",
                "Partidas",
                "Consultas avanzadas",
                "Estadisticas",
                "Datos sinteticos"
            ]
        )

        st.divider()

        st.caption("YAH Platform")
        st.caption("Modo de desarrollo")

        return opcion


# controla la navegacion entre las interfaces
def main():

    opcion = menu_lateral()

    if opcion == "Inicio":
        mostrar_inicio()

    elif opcion == "Usuarios":
        mostrar_usuarios()

    elif opcion == "Videojuegos":
        mostrar_videojuegos()

    elif opcion == "Versiones":
        mostrar_versiones()

    elif opcion == "Mundos":
        mostrar_mundos()

    elif opcion == "Partidas":
        mostrar_partidas()

    elif opcion == "Consultas avanzadas":
        mostrar_consultas()

    elif opcion == "Estadisticas":
        mostrar_estadisticas()

    elif opcion == "Datos sinteticos":
        mostrar_datos_sinteticos()


# punto de entrada del programa
if __name__ == "__main__":
    main()
