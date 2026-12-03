package de.soderer.swing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.TransferHandler;
import javax.swing.TransferHandler.TransferSupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless tests of {@link FileDropSupport}. Drops are simulated by calling the transfer handler with a
 * {@link TransferSupport}, which is used for pasting too.
 */
@SuppressWarnings("static-method")
public class FileDropSupportTest {
	@TempDir
	public File tempDirectory;

	/**
	 * Transferable offering a single flavor.
	 */
	private static Transferable transferable(final DataFlavor flavor, final Object data) {
		return new Transferable() {
			@Override
			public DataFlavor[] getTransferDataFlavors() {
				return new DataFlavor[] { flavor };
			}

			@Override
			public boolean isDataFlavorSupported(final DataFlavor otherFlavor) {
				return flavor.equals(otherFlavor);
			}

			@Override
			public Object getTransferData(final DataFlavor requestedFlavor) throws UnsupportedFlavorException {
				if (!flavor.equals(requestedFlavor)) {
					throw new UnsupportedFlavorException(requestedFlavor);
				}
				return data;
			}
		};
	}

	private static Transferable fileList(final File... files) {
		return transferable(DataFlavor.javaFileListFlavor, Arrays.asList(files));
	}

	private static boolean drop(final JTextField field, final Transferable transferable) {
		final TransferSupport support = new TransferSupport(field, transferable);
		final TransferHandler handler = field.getTransferHandler();
		return handler.canImport(support) && handler.importData(support);
	}

	private File createFile(final String name) throws Exception {
		final File file = new File(tempDirectory, name);
		assertTrue(file.createNewFile());
		return file;
	}

	private File createDirectory(final String name) {
		final File directory = new File(tempDirectory, name);
		assertTrue(directory.mkdir());
		return directory;
	}

	@Test
	public void testDropFileSetsAbsolutePath() throws Exception {
		final File file = createFile("data.csv");
		final JTextField field = new JTextField("old");
		FileDropSupport.install(field);

		assertTrue(drop(field, fileList(file)));
		assertEquals(file.getAbsolutePath(), field.getText());
	}

	@Test
	public void testDropOntoTextArea() throws Exception {
		final File file = createFile("data.json");
		final JTextArea area = new JTextArea();
		FileDropSupport.install(area, FileDropSupport.Accept.FILES);

		final TransferSupport support = new TransferSupport(area, fileList(file));
		assertTrue(area.getTransferHandler().canImport(support));
		assertTrue(area.getTransferHandler().importData(support));
		assertEquals(file.getAbsolutePath(), area.getText());
	}

	@Test
	public void testCallbackGetsDroppedFileAfterTextWasSet() throws Exception {
		final File file = createFile("data.csv");
		final JTextField field = new JTextField();
		final List<String> textsInCallback = new ArrayList<>();
		final List<File> droppedFiles = new ArrayList<>();
		FileDropSupport.install(field, FileDropSupport.Accept.FILES, droppedFile -> {
			droppedFiles.add(droppedFile);
			textsInCallback.add(field.getText());
		});

		assertTrue(drop(field, fileList(file)));
		assertEquals(List.of(file), droppedFiles);
		assertEquals(List.of(file.getAbsolutePath()), textsInCallback);
	}

	@Test
	public void testFirstAcceptedItemIsUsed() throws Exception {
		final File directory = createDirectory("folder");
		final File file = createFile("data.csv");

		final JTextField filesField = new JTextField();
		FileDropSupport.install(filesField, FileDropSupport.Accept.FILES);
		assertTrue(drop(filesField, fileList(directory, file)));
		assertEquals(file.getAbsolutePath(), filesField.getText());

		final JTextField directoriesField = new JTextField();
		FileDropSupport.install(directoriesField, FileDropSupport.Accept.DIRECTORIES);
		assertTrue(drop(directoriesField, fileList(file, directory)));
		assertEquals(directory.getAbsolutePath(), directoriesField.getText());

		final JTextField bothField = new JTextField();
		FileDropSupport.install(bothField, null);
		assertTrue(drop(bothField, fileList(directory, file)));
		assertEquals(directory.getAbsolutePath(), bothField.getText());
	}

	@Test
	public void testNoAcceptedItemKeepsText() throws Exception {
		final File directory = createDirectory("folder");
		final JTextField field = new JTextField("old");
		final List<File> droppedFiles = new ArrayList<>();
		FileDropSupport.install(field, FileDropSupport.Accept.FILES, droppedFiles::add);

		assertFalse(drop(field, fileList(directory)));
		assertEquals("old", field.getText());
		assertTrue(droppedFiles.isEmpty());
	}

	@Test
	public void testDisabledOrReadOnlyFieldRejectsDrop() throws Exception {
		final File file = createFile("data.csv");

		final JTextField disabledField = new JTextField("old");
		FileDropSupport.install(disabledField);
		disabledField.setEnabled(false);
		assertFalse(drop(disabledField, fileList(file)));
		assertEquals("old", disabledField.getText());

		final JTextField readOnlyField = new JTextField("old");
		FileDropSupport.install(readOnlyField);
		readOnlyField.setEditable(false);
		assertFalse(drop(readOnlyField, fileList(file)));
		assertEquals("old", readOnlyField.getText());
	}

	@Test
	public void testUriListIsSupported() throws Exception {
		final File file = createFile("data with space.csv");
		final String uriList = "# comment\r\n" + file.toURI() + "\r\n";
		final JTextField field = new JTextField();
		FileDropSupport.install(field);

		assertTrue(drop(field, transferable(FileDropSupport.URI_LIST_FLAVOR, uriList)));
		assertEquals(file.getAbsolutePath(), field.getText());
	}

	@Test
	public void testUriListWithoutFilesIsHandledAsText() {
		// Copied from a browser: the original handler gets it, text flavor is not offered here, so nothing is imported
		final JTextField field = new JTextField("old");
		FileDropSupport.install(field);

		assertFalse(drop(field, transferable(FileDropSupport.URI_LIST_FLAVOR, "https://www.example.com/\r\n")));
		assertEquals("old", field.getText());
	}

	@Test
	public void testTextTransferIsDelegatedToOriginalHandler() {
		final JTextField field = new JTextField();
		FileDropSupport.install(field);

		assertTrue(drop(field, new StringSelection("typed text")));
		assertEquals("typed text", field.getText());
		assertEquals(TransferHandler.COPY_OR_MOVE, field.getTransferHandler().getSourceActions(field));
	}

	@Test
	public void testInstallTwiceKeepsOriginalHandler() throws Exception {
		final File directory = createDirectory("folder");
		final JTextField field = new JTextField();
		FileDropSupport.install(field, FileDropSupport.Accept.FILES);
		final TransferHandler firstHandler = field.getTransferHandler();
		FileDropSupport.install(field, FileDropSupport.Accept.DIRECTORIES);

		assertFalse(firstHandler == field.getTransferHandler());
		assertTrue(drop(field, fileList(directory)));
		assertEquals(directory.getAbsolutePath(), field.getText());
		assertTrue(drop(field, new StringSelection("text")));
	}

	@Test
	public void testInstallWithoutFieldFails() {
		assertThrows(IllegalArgumentException.class, () -> FileDropSupport.install(null));
	}

	@Test
	public void testParseUriList() {
		final File file = new File(tempDirectory, "a.csv");
		final List<File> files = FileDropSupport.parseUriList("# comment\n\n" + file.toURI() + "\nhttps://www.example.com/\nno uri at all\n");
		assertEquals(List.of(file), files);
		assertTrue(FileDropSupport.parseUriList(null).isEmpty());
	}

	@Test
	public void testGetFilesOfUnsupportedTransfer() {
		assertTrue(FileDropSupport.getFiles(new StringSelection("text")).isEmpty());
		// Broken data of the file list flavor
		assertTrue(FileDropSupport.getFiles(transferable(DataFlavor.javaFileListFlavor, "no list")).isEmpty());
	}

	@Test
	public void testAccept() throws Exception {
		final File file = createFile("data.csv");
		final File directory = createDirectory("folder");
		assertTrue(FileDropSupport.Accept.FILES.accepts(file));
		assertFalse(FileDropSupport.Accept.FILES.accepts(directory));
		assertFalse(FileDropSupport.Accept.DIRECTORIES.accepts(file));
		assertTrue(FileDropSupport.Accept.DIRECTORIES.accepts(directory));
		assertTrue(FileDropSupport.Accept.FILES_AND_DIRECTORIES.accepts(file));
		assertTrue(FileDropSupport.Accept.FILES_AND_DIRECTORIES.accepts(directory));
		// Not yet existing paths are no directories
		assertTrue(FileDropSupport.Accept.FILES.accepts(new File(tempDirectory, "missing")));
		assertSame(FileDropSupport.Accept.FILES, FileDropSupport.Accept.valueOf("FILES"));
	}
}
